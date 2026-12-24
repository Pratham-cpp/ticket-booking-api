package com.ticketbooking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** What visitors and monitoring see when the database fails, and what the logs say. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ReliabilityTests {

	@Autowired
	private MockMvcTester mvc;

	@Autowired
	private PostgreSQLContainer postgres;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JwtEncoder jwtEncoder;

	/** A paused database accepts connections but never answers, which is worse than a stopped one. */
	@Test
	void databaseFailureIsReportedAndTheAppRecovers() {
		var docker = DockerClientFactory.instance().client();
		docker.pauseContainerCmd(postgres.getContainerId()).exec();
		try {
			var health = get("/actuator/health/readiness");
			assertThat(health).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
			assertThat(health).bodyJson().extractingPath("$.components.db.status").isEqualTo("DOWN");

			assertThat(get("/actuator/health/liveness")).hasStatusOk();

			var started = Instant.now();
			assertThat(get("/api/v1/events")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
			assertThat(Duration.between(started, Instant.now())).isLessThan(Duration.ofSeconds(10));
		}
		finally {
			docker.unpauseContainerCmd(postgres.getContainerId()).exec();
		}

		assertThat(get("/api/v1/events")).hasStatusOk();
		assertThat(get("/actuator/health/readiness")).hasStatusOk();
	}

	@Test
	void waitingForALockGivesUp() {
		transaction.executeWithoutResult(status -> {
			jdbc.execute("LOCK TABLE events");
			var started = Instant.now();

			// MockMvc would reuse this thread's transaction, so the request needs its own thread.
			var result = CompletableFuture.supplyAsync(() -> get("/api/v1/events")).join();

			assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
			assertThat(Duration.between(started, Instant.now())).isBetween(Duration.ofSeconds(3), Duration.ofSeconds(9));
			status.setRollbackOnly();
		});
	}

	@Test
	void requestIdIsInTheAnswerAndInTheLog(CapturedOutput output) {
		var first = get("/api/v1/events?page=0").getResponse().getHeader("X-Request-Id");
		var refused = get("/api/v1/bookings").getResponse().getHeader("X-Request-Id");

		assertThat(first).isNotBlank().isNotEqualTo(refused);
		assertThat(output).contains(first).contains(refused).doesNotContain("page=0");
	}

	@Test
	void metricsAreForAdminsOnly() {
		get("/api/v1/events");

		assertThat(get("/actuator/metrics/http.server.requests")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(metrics("USER")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(metrics("ADMIN")).hasStatusOk();
	}

	private MvcTestResult metrics(String role) {
		var token = TestTokens.create(jwtEncoder, 1, role, Instant.now().plusSeconds(60));
		return mvc.get()
			.uri("/actuator/metrics/http.server.requests")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.exchange();
	}

	private MvcTestResult get(String path) {
		return mvc.get().uri(path).exchange();
	}

}
