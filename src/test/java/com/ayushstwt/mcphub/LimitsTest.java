package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;

import com.ayushstwt.mcphub.config.McpHubProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

import static com.ayushstwt.mcphub.HubClient.json;
import static org.assertj.core.api.Assertions.assertThat;

/** That higher values than the ceilings are refused is covered by the tests of the properties. */
@HubTest
class LimitsTest {

	private static final String LIMITS = "/api/v1/limits";

	@LocalServerPort
	private int port;

	@Autowired
	private McpHubProperties properties;

	@Test
	void theLimitsAreThoseOfTheConfiguration() {
		JsonNode limits = json(new HubClient(port).get(LIMITS)).get("data");

		assertLimit(limits.get("runMessageChars"), properties.runs().maxMessageChars(), 32_000);
		assertLimit(limits.get("runSteps"), properties.runs().maxSteps(), 25);
		assertLimit(limits.get("dateRangeDays"), properties.analytics().maxRangeDays(), 366);
		assertThat(limits.at("/runMessageChars/configured").asInt()).as("not the default").isEqualTo(200);
	}

	@Test
	void theAnswerHasNothingButNumbers() {
		HttpResponse<String> response = new HubClient(port).get(LIMITS);

		JsonNode limits = json(response).get("data");
		assertThat(limits.propertyNames()).containsExactlyInAnyOrder("runMessageChars", "runSteps", "dateRangeDays");
		for (JsonNode limit : limits) {
			assertThat(limit.propertyNames()).containsExactlyInAnyOrder("configured", "ceiling");
			assertThat(limit).allMatch(JsonNode::isInt);
		}
		assertThat(response.body()).doesNotContain(HubTest.ADMIN_KEY, HubTest.SECRET_KEY, HubTest.PROVIDER_KEY,
				"dummy-model");
	}

	@Test
	void needsTheAdminKey() {
		HttpResponse<String> response = new HubClient(port).send("GET", LIMITS, null, null);

		assertThat(response.statusCode()).isEqualTo(401);
		assertThat(json(response).get("data").isNull()).isTrue();
	}

	private static void assertLimit(JsonNode limit, int configured, int ceiling) {
		assertThat(limit.get("configured").asInt()).isEqualTo(configured);
		assertThat(limit.get("ceiling").asInt()).isEqualTo(ceiling);
	}

}
