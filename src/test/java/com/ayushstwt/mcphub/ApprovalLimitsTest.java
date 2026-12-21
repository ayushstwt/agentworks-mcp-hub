package com.ayushstwt.mcphub;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.ayushstwt.mcphub.registry.ScriptedMcpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import static com.ayushstwt.mcphub.AgentFixture.pending;
import static com.ayushstwt.mcphub.AgentFixture.steps;
import static com.ayushstwt.mcphub.AgentFixture.uniqueSlug;
import static com.ayushstwt.mcphub.HubClient.json;
import static com.ayushstwt.mcphub.ScriptedModelClient.calls;
import static com.ayushstwt.mcphub.ScriptedModelClient.text;
import static org.assertj.core.api.Assertions.assertThat;

/** Approvals with one run at a time, a short timeout, a short tool timeout, fast sweeps and without stored content. */
@HubTest
@Import(ScriptedModelClient.Config.class)
@TestPropertySource(properties = { "mcphub.runs.timeout=3s", "mcphub.runs.max-concurrent=1",
		"mcphub.runs.tool-timeout=1s", "mcphub.runs.store-content=false", "mcphub.approvals.max-pending=2",
		"mcphub.approvals.max-state-chars=2000", "mcphub.runs.sweep-interval=200ms",
		"mcphub.approvals.sweep-interval=200ms" })
class ApprovalLimitsTest {

	@LocalServerPort
	private int port;

	@Autowired
	private ScriptedModelClient model;

	@Autowired
	private JdbcTemplate jdbc;

	private HubClient client;

	private AgentFixture hub;

	private TestMcpServer remote;

	private String slug;

	private long agent;

	@BeforeEach
	void createAgent() throws Exception {
		model.reset();
		client = new HubClient(port);
		hub = new AgentFixture(client);
		remote = new TestMcpServer(null);
		remote.addTool("mail", "Sends a mail", null, arguments -> "sent");
		remote.addTool("slow", "Takes long", null, arguments -> {
			ScriptedMcpServer.sleep(2000);
			return "late";
		});
		slug = uniqueSlug("tight");
		agent = hub.agentWithLevels(hub.register(slug, remote, null), "mail", "SENSITIVE", "slow", "SAFE");
	}

	@AfterEach
	void stopServer() throws Exception {
		remote.close();
	}

	@Test
	void aPausedRunHoldsNoSlotAndGoesOnWhenOneIsFree() throws Exception {
		JsonNode paused = pausedRun("dummy question");
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		model.then(prompt -> {
			started.countDown();
			await(release);
			return text("other");
		});

		CompletableFuture<JsonNode> other = CompletableFuture.supplyAsync(this::runWhenFree);
		assertThat(started.await(10, TimeUnit.SECONDS)).as("the slot of the paused run is free").isTrue();
		assertThat(remote.openSessions()).as("only the other run is connected").isLessThanOrEqualTo(1);
		assertThat(hub.decide(pending(paused).getFirst(), "APPROVE").statusCode()).isEqualTo(200);
		ScriptedMcpServer.sleep(500);
		assertThat(hub.trace(id(paused)).get("status").asString()).as("no free slot").isEqualTo("AWAITING_APPROVAL");
		assertThat(remote.calls()).isEmpty();
		release.countDown();

		assertThat(other.get(10, TimeUnit.SECONDS).get("status").asString()).isEqualTo("COMPLETED");
		assertThat(hub.awaitEnd(id(paused)).get("status").asString()).isEqualTo("COMPLETED");
		assertThat(remote.calls()).containsExactly("mail{to=dummy-recipient}");
	}

	@Test
	void theTimeoutCountsActiveTimeOnly() {
		JsonNode paused = pausedRun("dummy question");
		assertThat(activeMs(paused)).isLessThan(3000);
		// Longer than the timeout of the whole run.
		ScriptedMcpServer.sleep(3200);

		hub.decide(pending(paused).getFirst(), "APPROVE");

		assertThat(hub.awaitEnd(id(paused)).get("status").asString()).isEqualTo("COMPLETED");
	}

	@Test
	void aRunThatIsResumedNearItsLimitTimesOut() {
		JsonNode paused = pausedRun("dummy question");
		jdbc.update("update agent_run set active_ms = 2300 where id = ?", id(paused));
		model.then(prompt -> {
			ScriptedMcpServer.sleep(10_000);
			return text("late");
		});
		long start = System.nanoTime();

		hub.decide(pending(paused).getFirst(), "APPROVE");

		JsonNode run = hub.awaitEnd(id(paused));
		assertThat(run.get("status").asString()).isEqualTo("TIMED_OUT");
		assertThat(run.get("errorCode").isNull()).isTrue();
		assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(2500);
		assertThat(remote.calls()).as("never repeated").hasSizeLessThanOrEqualTo(1);
	}

	@Test
	void aToolCallHasItsOwnTimeout() {
		model.then(calls(slug + ".slow", "{}"));

		JsonNode run = runWhenFree();

		assertThat(run.get("status").asString()).isEqualTo("COMPLETED");
		assertThat(steps(run)).containsExactly("MODEL_CALL SUCCESS", "TOOL_CALL ERROR " + slug + ".slow",
				"MODEL_CALL SUCCESS");
		assertThat(run.at("/steps/1/durationMs").asLong()).isBetween(900L, 1900L);
	}

	@Test
	void theScheduledSweepsWork() {
		JsonNode paused = pausedRun("dummy question");
		jdbc.update("update agent_run_state set expires_at = now() where run_id = ?", id(paused));
		long stale = jdbc.queryForObject("""
				insert into agent_run (created_on, updated_on, is_active, is_deleted, agent_id, status, prompt_tokens,
				completion_tokens, started_at)
				values (now(), now(), true, false, ?, 'RUNNING', 0, 0, now() - interval '16 minutes') returning id""",
				Long.class, agent);

		for (int i = 0; i < 100 && (hub.trace(stale).get("status").asString().equals("RUNNING")
				|| hub.trace(id(paused)).get("status").asString().equals("AWAITING_APPROVAL")); i++) {
			ScriptedMcpServer.sleep(50);
		}

		assertThat(hub.trace(stale).get("errorCode").asString()).isEqualTo("E026");
		assertThat(hub.trace(id(paused)).get("errorCode").asString()).isEqualTo("E029");
	}

	@Test
	void withoutStoredContentItIsOnlyInTheEncryptedState() {
		JsonNode paused = pausedRun("dummy question");
		long id = pending(paused).getFirst();

		JsonNode listed = json(client.get("/api/v1/approvals?agentId=" + agent)).at("/data/0");
		assertThat(listed.get("arguments").isNull()).isTrue();
		assertThat(listed.get("argumentsNote").asString()).contains("open this approval");
		JsonNode approval = hub.approval(id);
		assertThat(approval.get("arguments").asString()).isEqualTo("{\"to\":\"dummy-recipient\"}");
		assertThat(approval.get("runInputMessage").asString()).isEqualTo("dummy question");
		assertNothingStored();

		hub.decide(id, "DENY");
		hub.awaitEnd(id(paused));

		JsonNode later = hub.approval(id);
		assertThat(later.get("arguments").isNull()).isTrue();
		assertThat(later.get("argumentsNote").asString()).isEqualTo("Content is not retained");
		assertThat(later.has("runInputMessage")).isFalse();
		assertNothingStored();
	}

	@Test
	void theNumberOfPendingApprovalsAndTheSizeOfTheStateAreLimited() {
		model.then(calls(slug + ".mail", "{\"n\":1}", slug + ".mail", "{\"n\":2}", slug + ".mail", "{\"n\":3}"));
		assertThat(runWhenFree().get("errorCode").asString()).isEqualTo("E030");

		model.then(calls(slug + ".mail", "{\"n\":\"" + "x".repeat(180) + "\"}", slug + ".mail",
				"{\"n\":\"" + "y".repeat(180) + "\"}", "z".repeat(1500), "{}"));
		JsonNode tooLarge = runWhenFree();
		assertThat(tooLarge.get("errorCode").asString()).isEqualTo("E032");
		assertThat(tooLarge.has("approvals")).isFalse();
	}

	private JsonNode pausedRun(String message) {
		model.then(calls(slug + ".mail", "{\"to\":\"dummy-recipient\"}"));
		JsonNode run = runWhenFree();
		assertThat(run.get("status").asString()).isEqualTo("AWAITING_APPROVAL");
		return run;
	}

	/** The slot of the run before is only free once its connections are closed. */
	private JsonNode runWhenFree() {
		var response = hub.start(agent, "dummy question");
		for (int i = 0; i < 100 && response.statusCode() == 429; i++) {
			ScriptedMcpServer.sleep(50);
			response = hub.start(agent, "dummy question");
		}
		assertThat(response.statusCode()).isEqualTo(201);
		return hub.trace(json(response).at("/data/id").asLong());
	}

	private void assertNothingStored() {
		assertThat(jdbc.queryForList("select row_to_json(r)::text from agent_run r union all "
				+ "select row_to_json(s)::text from agent_run_step s union all "
				+ "select row_to_json(t)::text from agent_run_state t union all "
				+ "select row_to_json(a)::text from approval_request a", String.class))
			.isNotEmpty()
			.noneMatch(row -> row.contains("dummy"));
	}

	private long activeMs(JsonNode run) {
		return jdbc.queryForObject("select active_ms from agent_run where id = ?", Long.class, id(run));
	}

	private static long id(JsonNode run) {
		return run.get("id").asLong();
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(5, TimeUnit.SECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

}
