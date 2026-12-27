package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.List;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.ayushstwt.mcphub.HubClient.json;
import static org.assertj.core.api.Assertions.assertThat;

/** The runs of all agents. The data is from June 2003, because other tests use the same database. */
@HubTest
class RunListTest {

	private static final String RUNS = "/api/v1/runs";

	private static final String JUNE = "?from=2003-06-01&to=2003-06-30";

	private static final String[] FIELDS = { "id", "agentId", "agentName", "status", "inputMessage", "finalAnswer",
			"errorCode", "promptTokens", "completionTokens", "startedAt", "finishedAt" };

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private EntityManagerFactory entityManagers;

	private HubClient client;

	@BeforeEach
	void loadData() {
		client = new HubClient(port);
		jdbc.update("""
				insert into agent (id, created_on, updated_on, is_active, is_deleted, name, slug, system_prompt, enabled)
				values (8301, now(), now(), true, false, 'First', 'run-list-1', 'private-prompt', true),
				(8302, now(), now(), true, true, 'Gone', 'run-list-2', 'private-prompt', true)
				""");
		// The ids are not in the order of time, and 830003 and 830004 started at the same moment.
		jdbc.update("""
				insert into agent_run (id, created_on, updated_on, is_active, is_deleted, agent_id, status, input_message,
				prompt_tokens, completion_tokens, active_ms, started_at)
				select id, now(), now(), true, false, agent, status, 'Hello', 10, 5, 100, cast(started as timestamptz)
				from (values (830001, 8301, 'COMPLETED', '2003-06-10T23:59:59.999999Z'),
				(830002, 8302, 'FAILED', '2003-06-02T00:00:00Z'),
				(830003, 8301, 'FAILED', '2003-06-05T12:00:00Z'),
				(830004, 8302, 'COMPLETED', '2003-06-05T12:00:00Z'),
				(830005, 8301, 'CANCELLED', '2003-06-11T00:00:00Z'),
				(830006, 8301, 'COMPLETED', '2003-06-01T23:59:59.999999Z')) as r (id, agent, status, started)
				""");
		jdbc.update("""
				insert into agent_run_step (created_on, updated_on, is_active, is_deleted, run_id, seq, type, outcome,
				duration_ms) select now(), now(), true, false, id, 1, 'MODEL_CALL', 'SUCCESS', 1 from agent_run
				where id between 830001 and 830006
				""");
	}

	@AfterEach
	void removeData() {
		jdbc.update("delete from agent_run_step where run_id between 830001 and 830006");
		jdbc.update("delete from agent_run where agent_id in (8301, 8302)");
		jdbc.update("delete from agent where id in (8301, 8302)");
	}

	@Test
	void allRunsNewestFirstWithTheNamesOfDeletedAgents() {
		JsonNode page = json(client.get(RUNS + JUNE));

		assertThat(ids(page)).containsExactly(830005L, 830001L, 830004L, 830003L, 830002L, 830006L);
		assertThat(page.get("data").valueStream().map(run -> run.get("agentName").asString())).containsExactly("First",
				"First", "Gone", "First", "Gone", "First");
		assertThat(page.get("data")).allSatisfy(
				run -> assertThat(run.propertyNames()).as("without steps").containsExactlyInAnyOrder(FIELDS));
		assertThat(page.at("/metadata/totalItems").asInt()).isEqualTo(6);
		assertThat(page.toString()).doesNotContain("private-prompt");
	}

	@Test
	void withoutFiltersNothingIsLeftOut() {
		JsonNode page = json(client.get(RUNS + "?size=100"));

		assertThat(page.at("/metadata/totalItems").asLong())
			.isEqualTo(jdbc.queryForObject("select count(*) from agent_run", Long.class));
		assertThat(ids(page)).isEqualTo(jdbc
			.queryForList("select id from agent_run order by started_at desc, id desc limit 100", Long.class));
		assertThat(json(client.get(RUNS)).at("/metadata/pageSize").asInt()).isEqualTo(20);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "none", textBlock = """
			?agentId=8302                                               | 830004 830002
			?agentId=8301&status=FAILED                                 | 830003
			?from=2003-06-01&to=2003-06-30&status=COMPLETED             | 830001 830004 830006
			?from=2003-06-02&to=2003-06-10                              | 830001 830004 830003 830002
			?from=2003-06-05&to=2003-06-05&agentId=8301&status=FAILED   | 830003
			?from=2003-06-20&to=2003-06-21                              | none
			?agentId=999999                                             | none
			""")
	void everyFilterWorksAloneAndTogether(String query, String expected) {
		JsonNode page = json(client.get(RUNS + query));

		List<Long> ids = expected == null ? List.of()
				: Arrays.stream(expected.split(" ")).map(Long::valueOf).toList();
		assertThat(ids(page)).isEqualTo(ids);
		assertThat(page.at("/metadata/totalItems").asInt()).isEqualTo(ids.size());
	}

	@Test
	void pagesDoNotOverlap() {
		assertThat(ids(json(client.get(RUNS + JUNE + "&size=3")))).containsExactly(830005L, 830001L, 830004L);
		JsonNode second = json(client.get(RUNS + JUNE + "&size=3&page=1"));
		assertThat(ids(second)).containsExactly(830003L, 830002L, 830006L);
		assertThat(second.at("/metadata/totalPages").asInt()).isEqualTo(2);
		JsonNode behind = json(client.get(RUNS + JUNE + "&size=3&page=2"));
		assertThat(ids(behind)).isEmpty();
		assertThat(behind.at("/metadata/totalItems").asInt()).isEqualTo(6);
	}

	@ParameterizedTest
	@CsvSource({ "status=OTHER, status", "agentId=x, agentId", "page=-1, page", "page=x, page", "size=0, size",
			"size=101, size", "from=2003-06-01, to", "to=2003-06-01, from", "from=2003-02-30&to=2003-03-01, from",
			"from=2003-06-01&to=soon, to", "from=2003-06-02&to=2003-06-01, from",
			// The limit of these tests is 31 days.
			"from=2003-06-01&to=2003-07-02, from", "from=1969-12-31&to=1970-01-01, from" })
	void invalidFiltersAreRefusedByName(String query, String field) {
		HttpResponse<String> response = client.get(RUNS + "?" + query);

		assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
		assertThat(json(response).get("errorCode").asString()).isEqualTo("E005");
		assertThat(json(response).at("/errors/0/field").asString()).isEqualTo(field);
	}

	@Test
	void theLongestRangeIsAccepted() {
		assertThat(client.get(RUNS + "?from=2003-06-01&to=2003-07-01").statusCode()).isEqualTo(200);
	}

	@Test
	void onlyTheAdminMayListRuns() {
		for (String key : new String[] { null, "wrong-key" }) {
			assertThat(client.send("GET", RUNS, null, key).statusCode()).isEqualTo(401);
		}
	}

	/** One for the runs, one for their number and one for the names. */
	@Test
	void theNumberOfStatementsDoesNotGrowWithThePage() {
		assertThat(statementsOf(RUNS + JUNE + "&size=1")).isEqualTo(3);
		assertThat(statementsOf(RUNS + JUNE + "&size=5")).isEqualTo(3);
		assertThat(statementsOf(AgentFixture.AGENTS + "/8301/runs?size=1"))
			.isEqualTo(statementsOf(AgentFixture.AGENTS + "/8301/runs?size=3"))
			.isEqualTo(3);
	}

	@Test
	void theListOfOneAgentIsAsBefore() {
		JsonNode page = json(client.get(AgentFixture.AGENTS + "/8301/runs"));

		assertThat(ids(page)).containsExactly(830005L, 830001L, 830003L, 830006L);
		assertThat(page.get("message").asString()).isEqualTo("Runs retrieved");
		assertThat(page.get("data")).allSatisfy(run -> {
			assertThat(run.propertyNames()).containsExactlyInAnyOrder(FIELDS);
			assertThat(run.get("agentName").asString()).isEqualTo("First");
		});
		assertThat(client.get(AgentFixture.AGENTS + "/8302/runs").statusCode()).as("deleted").isEqualTo(404);
		// It never had filters, and still ignores them.
		assertThat(ids(json(client.get(AgentFixture.AGENTS + "/8301/runs?status=FAILED&from=x")))).hasSize(4);
	}

	@Test
	void aSingleRunHasTheNameOfItsDeletedAgent() {
		JsonNode run = json(client.get(RUNS + "/830002")).get("data");

		assertThat(run.get("agentName").asString()).isEqualTo("Gone");
		assertThat(run.at("/steps/0/approvalId").isNull()).isTrue();
	}

	private long statementsOf(String path) {
		Statistics statistics = entityManagers.unwrap(SessionFactory.class).getStatistics();
		boolean enabled = statistics.isStatisticsEnabled();
		statistics.setStatisticsEnabled(true);
		try {
			long before = statistics.getPrepareStatementCount();
			assertThat(client.get(path).statusCode()).isEqualTo(200);
			return statistics.getPrepareStatementCount() - before;
		}
		finally {
			statistics.setStatisticsEnabled(enabled);
		}
	}

	private static List<Long> ids(JsonNode page) {
		return page.get("data").valueStream().map(run -> run.get("id").asLong()).toList();
	}

}
