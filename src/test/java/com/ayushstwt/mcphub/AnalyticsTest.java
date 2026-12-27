package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.TestPropertySource;

import static com.ayushstwt.mcphub.HubClient.json;
import static com.ayushstwt.mcphub.ScriptedModelClient.calls;
import static com.ayushstwt.mcphub.ScriptedModelClient.text;
import static org.assertj.core.api.Assertions.assertThat;

/** The numbers for {@code analytics-data.sql}. Has a database of its own, because some numbers cover all runs. */
@HubTest
@Import(ScriptedModelClient.Config.class)
@TestPropertySource(properties = "mcphub.analytics.query-timeout=2s")
@ExtendWith(OutputCaptureExtension.class)
class AnalyticsTest {

	private static final String ANALYTICS = "/api/v1/analytics/";

	private static final String WEEK = "?from=2001-03-01&to=2001-03-07";

	private static final String EMPTY = "?from=1999-01-01&to=1999-01-02";

	private static final List<String> ENDPOINTS = List.of("summary", "daily", "tools", "agents");

	@LocalServerPort
	private int port;

	@Autowired
	private ScriptedModelClient model;

	@Autowired
	private DataSource dataSource;

	@Autowired
	JdbcTemplate jdbc;

	private HubClient client;

	@BeforeEach
	void loadData() {
		client = new HubClient(port);
		model.reset();
		if (jdbc.queryForObject("select count(*) from agent where id = 9001", Long.class) == 0) {
			new ResourceDatabasePopulator(new ClassPathResource("analytics-data.sql")).execute(dataSource);
		}
	}

	@Test
	void summary() {
		// Active times of 1000 to 10000. Waits of 60 seconds and of 2 hours.
		assertData("summary" + WEEK, """
				{"from": "2001-03-01", "to": "2001-03-07", "runs": 14,
				"runsByStatus": {"RUNNING": 1, "AWAITING_APPROVAL": 1, "COMPLETED": 5, "FAILED": 4, "TIMED_OUT": 1,
				"MAX_STEPS_REACHED": 1, "CANCELLED": 1},
				"successRate": 0.4545, "runsWithMeasuredDuration": 10, "averageDurationMs": 5500,
				"p95DurationMs": 9550, "promptTokens": 1345, "completionTokens": 129, "averageSteps": 1.92,
				"toolCalls": 11, "toolErrors": 2, "toolDenied": 4,
				"approvals": {"requested": 6, "approved": 1, "denied": 2, "deniedByHub": 1, "pending": 1,
				"expired": 1, "cancelled": 1, "medianWaitMs": 3630000, "p95WaitMs": 6843000},
				"awaitingApprovalNow": 2, "dataAvailableFrom": "2001-02-28T23:59:59.999999Z"}""");
	}

	@Test
	void daily() {
		assertData("daily" + WEEK, """
				[{"date": "2001-03-01", "runs": 2, "completed": 2, "failed": 0, "promptTokens": 300,
				"completionTokens": 30, "toolCalls": 3, "approvalsRequested": 0},
				{"date": "2001-03-02", "runs": 2, "completed": 0, "failed": 2, "promptTokens": 110,
				"completionTokens": 6, "toolCalls": 2, "approvalsRequested": 0},
				{"date": "2001-03-03", "runs": 0, "completed": 0, "failed": 0, "promptTokens": 0,
				"completionTokens": 0, "toolCalls": 0, "approvalsRequested": 0},
				{"date": "2001-03-04", "runs": 2, "completed": 2, "failed": 0, "promptTokens": 400,
				"completionTokens": 40, "toolCalls": 2, "approvalsRequested": 2},
				{"date": "2001-03-05", "runs": 2, "completed": 0, "failed": 1, "promptTokens": 30,
				"completionTokens": 3, "toolCalls": 0, "approvalsRequested": 2},
				{"date": "2001-03-06", "runs": 4, "completed": 1, "failed": 3, "promptTokens": 435,
				"completionTokens": 43, "toolCalls": 3, "approvalsRequested": 1},
				{"date": "2001-03-07", "runs": 2, "completed": 0, "failed": 0, "promptTokens": 70,
				"completionTokens": 7, "toolCalls": 1, "approvalsRequested": 1}]""");
	}

	@Test
	void tools() {
		assertData("tools" + WEEK, """
				[{"tool": "seed.add", "calls": 6, "errors": 2, "denied": 1, "errorRate": 0.4,
				"averageDurationMs": 44, "neededApproval": 0},
				{"tool": "seed.mail", "calls": 3, "errors": 0, "denied": 2, "errorRate": 0.0,
				"averageDurationMs": 200, "neededApproval": 5},
				{"tool": "[unknown tool]", "calls": 1, "errors": 0, "denied": 1, "errorRate": null,
				"averageDurationMs": null, "neededApproval": 0},
				{"tool": "seed.Zip", "calls": 1, "errors": 0, "denied": 0, "errorRate": 0.0,
				"averageDurationMs": 5, "neededApproval": 0},
				{"tool": "seed.wipe", "calls": 0, "errors": 0, "denied": 0, "errorRate": null,
				"averageDurationMs": null, "neededApproval": 1}]""");
		assertThat(data("tools" + WEEK + "&limit=3").valueStream().map(tool -> tool.get("tool").asString()))
			.as("same number of calls: by name").containsExactly("seed.add", "seed.mail", "[unknown tool]");
	}

	@Test
	void agents() {
		assertData("agents" + WEEK, """
				[{"agentId": 9001, "agentName": "Alpha", "runs": 6, "successRate": 0.6, "averageSteps": 2.6,
				"promptTokens": 1000, "completionTokens": 100, "approvalsRequested": 1, "approvalDenialRate": 0.0},
				{"agentId": 9003, "agentName": "Gamma", "runs": 5, "successRate": 0.6667, "averageSteps": 1.5,
				"promptTokens": 230, "completionTokens": 23, "approvalsRequested": 5, "approvalDenialRate": 1.0},
				{"agentId": 9002, "agentName": "Beta", "runs": 3, "successRate": 0.0, "averageSteps": 1.33,
				"promptTokens": 115, "completionTokens": 6, "approvalsRequested": 0, "approvalDenialRate": null}]""");
		String sameNumberOfRuns = "agents?from=2001-03-04&to=2001-03-04";
		assertThat(data(sameNumberOfRuns).valueStream().map(agent -> agent.get("agentId").asInt()))
			.containsExactly(9001, 9003);
		assertThat(data(sameNumberOfRuns + "&limit=1").valueStream().map(agent -> agent.get("agentId").asInt()))
			.containsExactly(9001);
	}

	@Test
	void emptyRanges() {
		assertData("summary" + EMPTY, """
				{"from": "1999-01-01", "to": "1999-01-02", "runs": 0,
				"runsByStatus": {"RUNNING": 0, "AWAITING_APPROVAL": 0, "COMPLETED": 0, "FAILED": 0, "TIMED_OUT": 0,
				"MAX_STEPS_REACHED": 0, "CANCELLED": 0},
				"successRate": null, "runsWithMeasuredDuration": 0, "averageDurationMs": null,
				"p95DurationMs": null, "promptTokens": 0, "completionTokens": 0, "averageSteps": null,
				"toolCalls": 0, "toolErrors": 0, "toolDenied": 0,
				"approvals": {"requested": 0, "approved": 0, "denied": 0, "deniedByHub": 0, "pending": 0,
				"expired": 0, "cancelled": 0, "medianWaitMs": null, "p95WaitMs": null},
				"awaitingApprovalNow": 2, "dataAvailableFrom": "2001-02-28T23:59:59.999999Z"}""");
		assertThat(data("daily" + EMPTY).valueStream().map(day -> day.get("date").asString() + day.get("runs")))
			.containsExactly("1999-01-010", "1999-01-020");
		assertThat(data("tools" + EMPTY)).isEmpty();
		assertThat(data("agents" + EMPTY)).isEmpty();
	}

	@Test
	void aRangeWithOnlyUnfinishedRunsHasNoRates() {
		JsonNode summary = data("summary?from=2001-03-07&to=2001-03-07");

		assertThat(summary.get("runs").asInt()).isEqualTo(2);
		for (String field : List.of("successRate", "averageDurationMs", "p95DurationMs", "averageSteps")) {
			assertThat(summary.get(field).isNull()).as(field).isTrue();
		}
	}

	@Test
	void theLongestRangeIsAccepted() {
		assertThat(data("daily?from=2001-03-01&to=2001-03-31")).hasSize(31);
		assertThat(data("daily?from=9999-12-31&to=9999-12-31")).hasSize(1);
		assertThat(data("daily?from=1970-01-01&to=1970-01-01")).hasSize(1);
	}

	@ParameterizedTest
	@CsvSource({ "from, from=2001-03-02&to=2001-03-01", "from, from=2001-03-01&to=2001-04-01", "to, from=2001-03-01",
			"from, to=2001-03-01", "to, from=2001-03-01&to=", "from, from=01.03.2001&to=2001-03-01",
			"to, from=2001-03-01&to=2001-02-30", "from, from=2001-03-01T00:00:00Z&to=2001-03-01",
			"from, from=2001-03-01%2B05:30&to=2001-03-01", "from, from=1969-12-31&to=1970-01-01",
			"to, from=2001-03-01&to=%2B10000-01-01", "from, from=-999999999-01-01&to=2001-03-01" })
	void rejectsInvalidRanges(String field, String query) {
		for (String endpoint : ENDPOINTS) {
			assertInvalid(client.get(ANALYTICS + endpoint + "?" + query), field);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "101", "x" })
	void rejectsInvalidLimits(String limit) {
		assertInvalid(client.get(ANALYTICS + "tools?limit=" + limit), "limit");
		assertInvalid(client.get(ANALYTICS + "agents?limit=" + limit), "limit");
	}

	@Test
	void onlyTheAdminMayRead() {
		for (String endpoint : ENDPOINTS) {
			for (String key : new String[] { null, "wrong-key" }) {
				HttpResponse<String> response = client.send("GET", ANALYTICS + endpoint, null, key);
				assertError(response, 401, "E004");
				assertThat(json(response).get("path").asString()).isEqualTo(ANALYTICS + endpoint);
			}
			assertError(client.get("/analytics/" + endpoint), 403, "E010");
			assertError(client.post(ANALYTICS + endpoint, "{}"), 405, "E012");
		}
	}

	/** Compares all field names, so a new field has to be added here, too. */
	@Test
	void onlyTheDocumentedFieldsAreReturned() {
		List<String> envelope = List.of("status", "message", "data", "timestamp");
		for (String endpoint : ENDPOINTS) {
			assertThat(json(client.get(ANALYTICS + endpoint + WEEK)).propertyNames())
				.containsExactlyInAnyOrderElementsOf(envelope);
		}
		JsonNode summary = data("summary" + WEEK);
		assertThat(summary.propertyNames()).containsExactlyInAnyOrder("from", "to", "runs", "runsByStatus",
				"successRate", "runsWithMeasuredDuration", "averageDurationMs", "p95DurationMs", "promptTokens",
				"completionTokens", "averageSteps", "toolCalls", "toolErrors", "toolDenied", "approvals",
				"awaitingApprovalNow", "dataAvailableFrom");
		assertThat(summary.get("runsByStatus").propertyNames()).containsExactlyInAnyOrder("RUNNING",
				"AWAITING_APPROVAL", "COMPLETED", "FAILED", "TIMED_OUT", "MAX_STEPS_REACHED", "CANCELLED");
		assertThat(summary.get("approvals").propertyNames()).containsExactlyInAnyOrder("requested", "approved",
				"denied", "deniedByHub", "pending", "expired", "cancelled", "medianWaitMs", "p95WaitMs");
		assertThat(data("daily" + WEEK)).isNotEmpty().allSatisfy(day -> assertThat(day.propertyNames())
			.containsExactlyInAnyOrder("date", "runs", "completed", "failed", "promptTokens", "completionTokens",
					"toolCalls", "approvalsRequested"));
		assertThat(data("tools" + WEEK)).isNotEmpty().allSatisfy(tool -> assertThat(tool.propertyNames())
			.containsExactlyInAnyOrder("tool", "calls", "errors", "denied", "errorRate", "averageDurationMs",
					"neededApproval"));
		assertThat(data("agents" + WEEK)).isNotEmpty().allSatisfy(agent -> assertThat(agent.propertyNames())
			.containsExactlyInAnyOrder("agentId", "agentName", "runs", "successRate", "averageSteps",
					"promptTokens", "completionTokens", "approvalsRequested", "approvalDenialRate"));

		assertThat(client.bodies()).noneMatch(body -> body.contains("private-text"));
	}

	/** Every query has to wait for the lock, for longer than it may take. */
	@Test
	void aSlowQueryIsStopped(CapturedOutput output) throws Exception {
		List<HttpResponse<String>> responses = new ArrayList<>();
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
				ExecutorService requests = Executors.newVirtualThreadPerTaskExecutor()) {
			connection.setAutoCommit(false);
			try {
				statement.execute("lock table agent_run in access exclusive mode");
				List<Future<HttpResponse<String>>> running = ENDPOINTS.stream()
					.map(endpoint -> requests.submit(() -> client.get(ANALYTICS + endpoint + WEEK)))
					.toList();
				for (Future<HttpResponse<String>> response : running) {
					responses.add(response.get(30, TimeUnit.SECONDS));
				}
			}
			finally {
				connection.rollback();
				connection.setAutoCommit(true);
			}
		}

		assertThat(responses).hasSize(4).allSatisfy(response -> {
			assertError(response, 503, "E033");
			assertThat(json(response).propertyNames()).containsExactlyInAnyOrder("status", "message", "errorCode",
					"data", "path", "timestamp");
			assertThat(response.body()).doesNotContainIgnoringCase("select").doesNotContain("canceling", "57014");
		});
		assertThat(output).contains("E033 on " + ANALYTICS + "summary")
			.doesNotContain("canceling", "57014", "PSQLException", "count(*)", "QueryTimeout");
		assertThat(data("summary" + WEEK).get("runs").asInt()).as("the connections still work").isEqualTo(14);
		assertThat(jdbc.queryForObject("show statement_timeout", String.class)).isEqualTo("0");
	}

	/** Without dates, so this also covers the default range. No other test starts runs in this database. */
	@Test
	void countsRealRuns() throws Exception {
		AgentFixture hub = new AgentFixture(client);
		try (TestMcpServer remote = new TestMcpServer(null)) {
			remote.addTool("echo", "Echoes", null, arguments -> "private-text");
			remote.addTool("send", "Sends", null, arguments -> "private-text");
			long agent = hub.agentWithLevels(hub.register("real", remote, null), "echo", "SAFE", "send", "SENSITIVE");
			model.then(calls("real.echo", "{}", "private-text", "{}")).then(text("private-text"));
			assertThat(hub.run(agent, "private-text").get("status").asString()).isEqualTo("COMPLETED");
			model.then(calls("real.send", "{}")).then(text("private-text"));
			JsonNode paused = hub.run(agent, "private-text");
			assertThat(data("summary").get("awaitingApprovalNow").asInt()).isEqualTo(3);
			assertThat(hub.decide(AgentFixture.pending(paused).getFirst(), "DENY").statusCode()).isEqualTo(200);
			assertThat(hub.awaitEnd(paused.get("id").asLong()).get("status").asString()).isEqualTo("COMPLETED");

			HubClient reader = new HubClient(port);
			JsonNode summary = json(reader.get(ANALYTICS + "summary")).get("data");
			LocalDate today = LocalDate.now(ZoneOffset.UTC);
			assertThat(summary.get("to").asString()).isEqualTo(today.toString());
			assertThat(summary.get("from").asString()).isEqualTo(today.minusDays(6).toString());
			assertThat(summary.at("/runsByStatus/COMPLETED").asInt()).isEqualTo(2);
			assertThat(summary.get("averageSteps").asDouble()).isEqualTo(2);
			assertThat(summary.get("promptTokens").asInt()).isEqualTo(40);
			assertThat(summary.get("completionTokens").asInt()).isEqualTo(20);
			assertThat(summary.get("toolCalls").asInt()).isEqualTo(3);
			assertThat(summary.get("toolDenied").asInt()).isEqualTo(2);
			assertThat(summary.at("/approvals/denied").asInt()).isEqualTo(1);
			assertThat(summary.at("/approvals/deniedByHub").asInt()).isZero();
			assertThat(summary.at("/approvals/medianWaitMs").isNull()).isFalse();
			assertThat(summary.get("awaitingApprovalNow").asInt()).isEqualTo(2);
			JsonNode days = json(reader.get(ANALYTICS + "daily")).get("data");
			assertThat(days).hasSize(7);
			assertThat(days.valueStream().mapToInt(day -> day.get("runs").asInt()).sum()).isEqualTo(2);
			assertThat(json(reader.get(ANALYTICS + "tools")).get("data")
				.valueStream()
				.map(tool -> tool.get("tool").asString() + " " + tool.get("denied") + " " + tool.get("neededApproval")))
				.containsExactly("[unknown tool] 1 0", "real.echo 0 0", "real.send 1 1");
			JsonNode agents = json(reader.get(ANALYTICS + "agents")).get("data");
			assertThat(agents).hasSize(1);
			assertThat(agents.at("/0/approvalDenialRate").asDouble()).isEqualTo(1);
			assertThat(reader.bodies()).noneMatch(body -> body.contains("private-text"));
		}
	}

	private JsonNode data(String pathAndQuery) {
		HttpResponse<String> response = client.get(ANALYTICS + pathAndQuery);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		assertThat(json(response).get("status").asString()).isEqualTo("success");
		return json(response).get("data");
	}

	private void assertData(String pathAndQuery, String expected) {
		JsonMapper mapper = JsonMapper.shared();
		assertThat(data(pathAndQuery).toPrettyString()).isEqualTo(mapper.readTree(expected).toPrettyString());
	}

	private static void assertInvalid(HttpResponse<String> response, String field) {
		assertError(response, 400, "E005");
		assertThat(json(response).get("errors")).hasSize(1);
		assertThat(json(response).at("/errors/0/field").asString()).isEqualTo(field);
	}

	private static void assertError(HttpResponse<String> response, int status, String code) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = json(response);
		assertThat(body.get("status").asString()).isEqualTo("error");
		assertThat(body.get("errorCode").asString()).isEqualTo(code);
		assertThat(body.get("data").isNull()).isTrue();
	}

}
