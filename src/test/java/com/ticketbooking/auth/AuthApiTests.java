package com.ticketbooking.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.UnsupportedEncodingException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.jayway.jsonpath.JsonPath;
import com.ticketbooking.IntegrationTest;

/** Not rolled back, because refresh tokens depend on real commits. Each test uses a new email. */
@IntegrationTest
class AuthApiTests {

	private static final String PASSWORD = "correct-horse";

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtDecoder jwtDecoder;

	private final String email = UUID.randomUUID() + "@example.com";

	@Test
	void signupCreatesUserWithHashedPassword() {
		var result = signup(email, PASSWORD);

		assertThat(result).hasStatus(HttpStatus.CREATED);
		assertThat(result).bodyJson().extractingPath("$.role").isEqualTo("USER");
		assertThat(result).bodyText().doesNotContain("password");
		assertThat(jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email))
			.startsWith("$2")
			.doesNotContain(PASSWORD);
	}

	@Test
	void signupCannotChooseARole() {
		var result = post("/signup", """
				{"email": "%s", "password": "%s", "role": "ADMIN"}""".formatted(email, PASSWORD));

		assertThat(result).hasStatus(HttpStatus.CREATED);
		assertThat(result).bodyJson().extractingPath("$.role").isEqualTo("USER");
	}

	@Test
	void signupRejectsTakenEmailInAnyCase() {
		signup(email, PASSWORD);

		assertThat(signup(email.toUpperCase(), PASSWORD)).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void signupRejectsInvalidInput() {
		assertThat(signup("not-an-email", PASSWORD)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(signup(email, "short")).hasStatus(HttpStatus.BAD_REQUEST);
		// 40 characters, but 80 bytes: more than BCrypt can hash.
		assertThat(signup(email, "é".repeat(40))).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(post("/signup", "{}")).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void loginReturnsAccessTokenForTheUser() {
		signup(email, PASSWORD);

		var result = login(email, PASSWORD);

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.expires_in").isEqualTo(900);
		var jwt = jwtDecoder.decode(read(result, "$.access_token"));
		assertThat(jwt.getClaimAsString("role")).isEqualTo("USER");
		assertThat(jwt.getSubject())
			.isEqualTo(jdbc.queryForObject("SELECT id::text FROM users WHERE email = ?", String.class, email));
		assertThat(jwt.getExpiresAt()).isBefore(Instant.now().plusSeconds(901));
	}

	@Test
	void loginGivesTheSameAnswerForWrongPasswordAndUnknownEmail() throws Exception {
		signup(email, PASSWORD);

		var wrongPassword = login(email, "wrong-password");
		var unknownEmail = login("nobody-" + email, PASSWORD);

		assertThat(wrongPassword).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(unknownEmail).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(wrongPassword.getResponse().getContentAsString())
			.isEqualTo(unknownEmail.getResponse().getContentAsString());
		assertThat(login(email, "x".repeat(100))).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void refreshSwapsTheTokenForANewOne() {
		String first = signupAndLogin();

		var result = refresh(first);

		assertThat(result).hasStatusOk();
		String second = read(result, "$.refresh_token");
		assertThat(second).isNotEqualTo(first);
		assertThat(refresh(second)).hasStatusOk();
	}

	@Test
	void reusingARefreshTokenCancelsThatLoginOnly() {
		String first = signupAndLogin();
		String otherDevice = read(login(email, PASSWORD), "$.refresh_token");
		String second = read(refresh(first), "$.refresh_token");

		assertThat(refresh(first)).hasStatus(HttpStatus.UNAUTHORIZED);

		assertThat(refresh(second)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(refresh(otherDevice)).hasStatusOk();
	}

	@Test
	void simultaneousRefreshesSucceedOnlyOnce() throws Exception {
		String token = signupAndLogin();
		int threads = 8;
		var barrier = new CyclicBarrier(threads);
		Callable<Integer> attempt = () -> {
			barrier.await();
			return refresh(token).getResponse().getStatus();
		};

		try (var executor = Executors.newFixedThreadPool(threads)) {
			var futures = executor.invokeAll(Collections.nCopies(threads, attempt));
			var statuses = new ArrayList<Integer>();
			for (var future : futures) {
				statuses.add(future.get());
			}
			assertThat(statuses).containsOnlyOnce(200);
			assertThat(statuses).filteredOn(status -> status == 401).hasSize(threads - 1);
		}
	}

	@Test
	void expiredAndUnknownRefreshTokensAreRejected() {
		String token = signupAndLogin();
		jdbc.update("""
				UPDATE refresh_tokens SET expires_at = now() - interval '1 second'
				WHERE user_id = (SELECT id FROM users WHERE email = ?)""", email);

		assertThat(refresh(token)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(refresh("made-up")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void refreshTokensAreStoredOnlyAsHashes() {
		String token = signupAndLogin();

		List<String> stored = jdbc.queryForList("SELECT token_hash FROM refresh_tokens", String.class);

		assertThat(stored).isNotEmpty().doesNotContain(token);
	}

	@Test
	void logoutCancelsTheRefreshToken() {
		String token = signupAndLogin();

		assertThat(post("/logout", refreshBody(token))).hasStatus(HttpStatus.NO_CONTENT);

		assertThat(refresh(token)).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void refreshPicksUpAChangedRole() {
		String token = signupAndLogin();
		jdbc.update("UPDATE users SET role = 'ADMIN' WHERE email = ?", email);

		var jwt = jwtDecoder.decode(read(refresh(token), "$.access_token"));

		assertThat(jwt.getClaimAsString("role")).isEqualTo("ADMIN");
	}

	private String signupAndLogin() {
		signup(email, PASSWORD);
		return read(login(email, PASSWORD), "$.refresh_token");
	}

	private MvcTestResult signup(String email, String password) {
		return post("/signup", credentials(email, password));
	}

	private MvcTestResult login(String email, String password) {
		return post("/login", credentials(email, password));
	}

	private MvcTestResult refresh(String token) {
		return post("/refresh", refreshBody(token));
	}

	private MvcTestResult post(String path, String body) {
		return mvc.post().uri("/api/v1/auth" + path).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
	}

	private static String credentials(String email, String password) {
		return """
				{"email": "%s", "password": "%s"}""".formatted(email, password);
	}

	private static String refreshBody(String token) {
		return """
				{"refresh_token": "%s"}""".formatted(token);
	}

	private static String read(MvcTestResult result, String path) {
		try {
			return JsonPath.read(result.getResponse().getContentAsString(), path);
		}
		catch (UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
