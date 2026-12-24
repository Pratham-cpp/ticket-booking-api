import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL;
const JSON_HEADER = { 'Content-Type': 'application/json' };
const USERS = 20;

const hotSeatWins = new Counter('hot_seat_wins');

// A 409 means "someone else has that seat". It is a correct answer, not a failure.
http.setResponseCallback(http.expectedStatuses(200, 201, 409));

export const options = {
  scenarios: {
    // Up to 50 people browse, book, pay and look at their bookings.
    shoppers: {
      executor: 'ramping-vus',
      exec: 'shop',
      stages: [
        { duration: '5s', target: 50 },
        { duration: '30s', target: 50 },
        { duration: '3s', target: 0 },
      ],
    },
    // Then 100 people try to book the same seat at once.
    hot_seat: {
      executor: 'per-vu-iterations',
      exec: 'fightForOneSeat',
      vus: 100,
      iterations: 1,
      startTime: '42s',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
    hot_seat_wins: ['count==1'],
    // One line for each kind of request in the summary.
    'http_req_duration{name:list events}': ['p(95)<500'],
    'http_req_duration{name:list seats}': ['p(95)<500'],
    'http_req_duration{name:book}': ['p(95)<500'],
    'http_req_duration{name:confirm}': ['p(95)<500'],
    'http_req_duration{name:my bookings}': ['p(95)<500'],
    'http_req_duration{name:hot seat}': ['p(95)<2000'],
  },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  const run = Date.now();
  const tokens = [];
  for (let i = 0; i < USERS; i++) {
    const body = JSON.stringify({ email: `load-${run}-${i}@example.com`, password: 'load-test-only' });
    http.post(`${BASE}/auth/signup`, body, { headers: JSON_HEADER });
    tokens.push(http.post(`${BASE}/auth/login`, body, { headers: JSON_HEADER }).json('access_token'));
  }
  const events = [];
  for (let page = 0; page < 4; page++) {
    events.push(...http.get(`${BASE}/events?size=50&page=${page}`).json('items').map((event) => event.id));
  }
  // The shoppers never use this event, so its first free seat is still free when the fight starts.
  const hotEvent = http.get(`${BASE}/events?size=1&page=900`).json('items')[0].id;
  const hotSeat = freeSeats(hotEvent)[0].id;
  return { tokens, events, hotEvent, hotSeat };
}

export function shop(data) {
  const headers = headersFor(data);
  http.get(`${BASE}/events?page=${Math.floor(Math.random() * 10)}`, { tags: { name: 'list events' } });

  const eventId = pick(data.events);
  const seat = pick(freeSeats(eventId));
  if (seat) {
    const booked = book(headers, eventId, seat.id, 'book');
    check(booked, { 'booked, or seat just taken': (r) => r.status === 201 || r.status === 409 });
    if (booked.status === 201) {
      const paid = http.post(`${BASE}/bookings/${booked.json('id')}/confirm`, null, {
        headers: { ...headers, 'Idempotency-Key': `${__VU}-${__ITER}-${Date.now()}` },
        tags: { name: 'confirm' },
      });
      check(paid, { confirmed: (r) => r.status === 200 && r.json('status') === 'CONFIRMED' });
    }
  }

  const mine = http.get(`${BASE}/bookings`, { headers, tags: { name: 'my bookings' } });
  check(mine, { 'my bookings loaded': (r) => r.status === 200 });
  sleep(0.2 + Math.random() * 0.4);
}

export function fightForOneSeat(data) {
  const result = book(headersFor(data), data.hotEvent, data.hotSeat, 'hot seat');
  check(result, { 'won, or told no': (r) => r.status === 201 || r.status === 409 });
  if (result.status === 201) hotSeatWins.add(1);
}

function headersFor(data) {
  return { ...JSON_HEADER, Authorization: `Bearer ${data.tokens[__VU % data.tokens.length]}` };
}

function freeSeats(eventId) {
  const seats = http.get(`${BASE}/events/${eventId}/seats`, { tags: { name: 'list seats' } }).json();
  return seats.filter((seat) => seat.status === 'AVAILABLE');
}

function book(headers, eventId, seatId, name) {
  return http.post(`${BASE}/bookings`, JSON.stringify({ event_id: eventId, seat_ids: [seatId] }), {
    headers,
    tags: { name },
  });
}

function pick(items) {
  return items[Math.floor(Math.random() * items.length)];
}
