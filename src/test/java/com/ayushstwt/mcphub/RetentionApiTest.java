package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import javax.sql.DataSource;

import com.ayushstwt.mcphub.service.RetentionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.TestPropertySource;

import static com.ayushstwt.mcphub.HubClient.json;
import static org.assertj.core.api.Assertions.assertThat;

/** The preview, and what the other endpoints return after a sweep over {@code retention-data.sql}. */
@HubTest
@TestPropertySource(properties = "mcphub.retention.runs-days=30")
@ExtendWith(OutputCaptureExtension.class)
class RetentionApiTest {

	private static final String PREVIEW = "/api/v1/retention/preview";

	@LocalServerPort
	private int port;

	@Autowired
	private RetentionService retention;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	private HubClient client;

	@BeforeEach
	void loadData() {
		client = new HubClient(port);
		clear();
		new ResourceDatabasePopulator(new ClassPathResource("retention-data.sql")).execute(dataSource);
	}

	@Test
	void thePreviewCountsAndDeletesNothing(CapturedOutput output) {
		JsonNode body = json(client.get(PREVIEW));

		assertThat(body.propertyNames()).containsExactlyInAnyOrder("status", "message", "data", "timestamp");
		JsonNode data = body.get("data");
		assertThat(data.propertyNames()).containsExactlyInAnyOrder("enabled", "runsDays", "cutoff", "runsToDelete",
				"stepsToDelete", "approvalsToDelete", "oldestRunStartedAt");
		assertThat(data.get("enabled").asBoolean()).isTrue();
		assertThat(data.get("runsDays").asInt()).isEqualTo(30);
		assertThat(Instant.parse(data.get("cutoff").asString()))
			.isEqualTo(LocalDate.now(ZoneOffset.UTC).minusDays(30).atStartOfDay().toInstant(ZoneOffset.UTC));
		assertThat(data.get("runsToDelete").asInt()).isEqualTo(5);
		assertThat(data.get("stepsToDelete").asInt()).isEqualTo(10);
		assertThat(data.get("approvalsToDelete").asInt()).isEqualTo(5);
		assertThat(Instant.parse(data.get("oldestRunStartedAt").asString())).isEqualTo(startOf(880000202));
		assertThat(jdbc.queryForObject("select count(*) from agent_run", Long.class)).isEqualTo(16);
		assertThat(client.bodies()).noneMatch(text -> text.contains("private-text") || text.contains("880000"));
		assertThat(output).doesNotContain("private-text", "880000", HubTest.ADMIN_KEY);
	}

	/** The young runs are 10 days old, and both are in the data in the same number. */
	@Test
	void anotherPeriodCanBePreviewed() {
		JsonNode week = json(client.get(PREVIEW + "?days=7")).get("data");

		assertThat(week.get("enabled").asBoolean()).isTrue();
		assertThat(week.get("runsDays").asInt()).isEqualTo(7);
		assertThat(Instant.parse(week.get("cutoff").asString()))
			.isEqualTo(LocalDate.now(ZoneOffset.UTC).minusDays(7).atStartOfDay().toInstant(ZoneOffset.UTC));
		assertThat(week.get("runsToDelete").asInt()).isEqualTo(10);
		assertThat(json(client.get(PREVIEW + "?days=3650")).at("/data/runsToDelete").asInt()).isZero();
		assertThat(json(client.get(PREVIEW + "?days=30")).get("data")).isEqualTo(json(client.get(PREVIEW)).get("data"));
		assertThat(jdbc.queryForObject("select count(*) from agent_run", Long.class)).isEqualTo(16);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "6", "3651", "-7", "x", "7.5", "99999999999" })
	void otherPeriodsAreRefused(String days) {
		HttpResponse<String> response = client.get(PREVIEW + "?days=" + days);

		assertError(response, 400, "E005");
		assertThat(json(response).at("/errors/0/field").asString()).isEqualTo("days");
	}

	@Test
	void onlyTheAdminMaySeeThePreview() {
		for (String key : new String[] { null, "wrong-key" }) {
			assertError(client.send("GET", PREVIEW, null, key), 401, "E004");
		}
		assertError(client.post(PREVIEW, "{}"), 405, "E012");
	}

	@Test
	void aSlowPreviewIsStopped(CapturedOutput output) throws Exception {
		HttpResponse<String> response;
		try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
			connection.setAutoCommit(false);
			try {
				statement.execute("lock table agent_run in access exclusive mode");
				response = client.get(PREVIEW);
			}
			finally {
				connection.rollback();
				connection.setAutoCommit(true);
			}
		}

		assertError(response, 503, "E034");
		assertThat(output).contains("E034 on " + PREVIEW).doesNotContain("canceling", "PSQLException", "count(*)");
	}

	@Test
	void theOtherEndpointsAfterASweep() {
		LocalDate old = LocalDate.now(ZoneOffset.UTC).minusDays(100);
		LocalDate young = LocalDate.now(ZoneOffset.UTC).minusDays(10);
		JsonNode youngBefore = summary(young.minusDays(1), young);
		assertThat(summary(old.minusDays(1), old).get("runs").asInt()).isGreaterThanOrEqualTo(7);
		long approval = jdbc.queryForObject("select id from approval_request where run_id = 880000101", Long.class);

		retention.sweep();

		JsonNode oldAfter = summary(old.minusDays(1), old);
		assertThat(oldAfter.at("/runsByStatus/COMPLETED").asInt()).isZero();
		assertThat(oldAfter.at("/runsByStatus/TIMED_OUT").asInt()).isZero();
		assertThat(oldAfter.at("/runsByStatus/RUNNING").asInt()).isEqualTo(1);
		assertThat(oldAfter.at("/runsByStatus/AWAITING_APPROVAL").asInt()).isEqualTo(1);
		assertThat(summary(young.minusDays(1), young)).isEqualTo(youngBefore);
		assertThat(youngBefore.get("runs").asInt()).isEqualTo(7);
		assertThat(Instant.parse(oldAfter.get("dataAvailableFrom").asString())).isEqualTo(startOf(880000202));
		assertError(client.get("/api/v1/runs/880000101"), 404, "E018");
		assertError(client.get("/api/v1/approvals/" + approval), 404, "E027");
		assertThat(client.get("/api/v1/runs/880000011").statusCode()).isEqualTo(200);
	}

	@Test
	void dataAvailableFromMovesWithThePurge() {
		jdbc.update("delete from agent_run_state");
		jdbc.update("delete from approval_request");
		jdbc.update("delete from agent_run_step");
		jdbc.update("delete from agent_run where id in (880000201, 880000202, 880000106, 880000107)");
		LocalDate today = LocalDate.now(ZoneOffset.UTC);
		assertThat(Instant.parse(summary(today, today).get("dataAvailableFrom").asString())).isEqualTo(startOf(880000101));

		retention.sweep();

		assertThat(Instant.parse(summary(today, today).get("dataAvailableFrom").asString())).isEqualTo(startOf(880000011));

		clear();
		assertThat(summary(today, today).get("dataAvailableFrom").isNull()).isTrue();
		assertThat(json(client.get(PREVIEW)).at("/data/oldestRunStartedAt").isNull()).isTrue();
	}

	private void clear() {
		for (String table : new String[] { "agent_run_state", "approval_request", "agent_run_step", "agent_run" }) {
			jdbc.update("delete from " + table);
		}
		jdbc.update("delete from agent where id = 880000000");
	}

	private Instant startOf(long run) {
		return jdbc.queryForObject("select started_at from agent_run where id = ?", (row, number) -> row
			.getTimestamp(1)
			.toInstant(), run);
	}

	private JsonNode summary(LocalDate from, LocalDate to) {
		HttpResponse<String> response = client.get("/api/v1/analytics/summary?from=" + from + "&to=" + to);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return json(response).get("data");
	}

	private static void assertError(HttpResponse<String> response, int status, String code) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		assertThat(json(response).get("errorCode").asString()).isEqualTo(code);
		assertThat(json(response).get("data").isNull()).isTrue();
	}

}
