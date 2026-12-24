package com.ticketbooking;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/** The pipeline reads these pages without logging in, to check each deployment. */
@IntegrationTest
class ActuatorTests {

	@Autowired
	private MockMvcTester mvc;

	@Test
	void healthIsPublic() {
		assertThat(mvc.get().uri("/actuator/health")).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("UP");
	}

	@Test
	void infoShowsOnlyTheVersion() {
		assertThat(mvc.get().uri("/actuator/info")).hasStatusOk()
			.bodyJson()
			.isStrictlyEqualTo("{\"app\": {\"version\": \"local\"}}");
	}

	@Test
	void otherActuatorPagesAreNotPublic() {
		assertThat(mvc.get().uri("/actuator/env")).hasStatus(401);
	}

}
