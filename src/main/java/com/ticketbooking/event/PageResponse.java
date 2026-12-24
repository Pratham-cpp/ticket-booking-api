package com.ticketbooking.event;

import java.util.List;

/** One page of a list. {@code totalCount} counts the items on every page, not just this one. */
record PageResponse<T>(List<T> items, int page, int size, long totalCount) {
}
