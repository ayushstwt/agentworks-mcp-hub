package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;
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

import static com.ayushstwt.mcphub.AgentFixture.steps;
import static com.ayushstwt.mcphub.AgentFixture.uniqueSlug;
import static com.ayushstwt.mcphub.HubClient.json;
import static com.ayushstwt.mcphub.ScriptedModelClient.calls;
import static com.ayushstwt.mcphub.ScriptedModelClient.text;
import static org.assertj.core.api.Assertions.assertThat;

/** Runs with a short timeout, one at a time, and without stored content. */
@HubTest
@Import(ScriptedModelClient.Config.class)
@TestPropertySource(properties = { "mcphub.runs.timeout=2s", "mcphub.runs.max-concurrent=1",
		"mcphub.runs.store-content=false" })
class AgentRunLimitsTest {

	@LocalServerPort
	private int port;

	@Autowired
	private ScriptedModelClient model;

	@Autowired
	private JdbcTemplate jdbc;

	private AgentFixture hub;

	private TestMcpServer remote;

	private String slug;

	private long agent;

	@BeforeEach
	void createAgent() throws Exception {
		model.reset();
		hub = new AgentFixture(new HubClient(port));
		remote = new TestMcpServer(null);
		remote.addTool("echo", "Echoes", null, arguments -> "dummy-result");
		remote.addTool("slow", "Takes long", null, arguments -> {
			ScriptedMcpServer.sleep(2800);
			return "late";
		});
		slug = uniqueSlug("limits");
		agent = hub.agentWith(hub.register(slug, remote, null), "echo", "slow");
	}

	@AfterEach
	void stopServer() throws Exception {
		remote.close();
	}

	@Test
	void aTimeoutInAToolCallEndsTheRunAndClosesTheClients() throws Exception {
		model.then(calls(slug + ".slow", "{}", slug + ".echo", "{}"));

		JsonNode run = runWhenFree();

		assertThat(run.get("status").asString()).isEqualTo("TIMED_OUT");
		assertThat(steps(run)).containsExactly("MODEL_CALL SUCCESS", "TOOL_CALL ERROR " + slug + ".slow");
		awaitClosed();
		assertThat(remote.calls()).as("nothing runs after the timeout").containsExactly("slow{}");
		assertThat(hub.trace(run.get("id").asLong())).isEqualTo(run);
	}

	@Test
	void aTimeoutInAModelCallEndsTheRunAndClosesTheClients() throws Exception {
		model.then(prompt -> {
			ScriptedMcpServer.sleep(10_000);
			return text("late");
		});

		JsonNode run = runWhenFree();

		assertThat(run.get("status").asString()).isEqualTo("TIMED_OUT");
		assertThat(run.get("finalAnswer").isNull()).isTrue();
		assertThat(steps(run)).containsExactly("MODEL_CALL ERROR");
		awaitClosed();
	}

	@Test
	void runsBeyondTheLimitAreRejected() throws Exception {
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		model.then(prompt -> {
			started.countDown();
			try {
				release.await(5, TimeUnit.SECONDS);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			return text("first");
		});
		CompletableFuture<HttpResponse<String>> first = CompletableFuture.supplyAsync(this::startWhenFree);
		assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

		HttpResponse<String> second = hub.start(agent, "Go");
		release.countDown();

		assertThat(second.statusCode()).isEqualTo(429);
		assertThat(json(second).get("errorCode").asString()).isEqualTo("E021");
		assertThat(json(first.get(10, TimeUnit.SECONDS)).at("/data/status").asString()).isEqualTo("COMPLETED");
		assertThat(startWhenFree().statusCode()).as("the slot is free again").isEqualTo(201);
	}

	@Test
	void withoutStoredContentOnlyMetadataIsKept() {
		model.then(calls(slug + ".echo", "{\"x\":\"dummy-argument\"}", "dummy-name", "{}"))
			.then(text("dummy-answer"));

		HttpResponse<String> response = startWhenFree();

		assertThat(json(response).at("/data/finalAnswer").asString()).as("returned once").isEqualTo("dummy-answer");
		JsonNode run = hub.trace(json(response).at("/data/id").asLong());
		assertThat(run.get("finalAnswer").isNull()).isTrue();
		assertThat(run.get("inputMessage").isNull()).isTrue();
		assertThat(run.get("promptTokens").asInt()).isEqualTo(20);
		assertThat(steps(run)).containsExactly("MODEL_CALL SUCCESS", "TOOL_CALL DENIED [unknown tool]",
				"TOOL_CALL SUCCESS " + slug + ".echo", "MODEL_CALL SUCCESS");
		assertThat(jdbc.queryForList("select row_to_json(r)::text from agent_run r union all "
				+ "select row_to_json(s)::text from agent_run_step s", String.class))
			.isNotEmpty()
			.noneMatch(row -> row.contains("dummy"));
	}

	private JsonNode runWhenFree() {
		HttpResponse<String> response = startWhenFree();
		assertThat(response.statusCode()).isEqualTo(201);
		return hub.trace(json(response).at("/data/id").asLong());
	}

	/** The slot of the run before is only free once its connections are closed. */
	private HttpResponse<String> startWhenFree() {
		HttpResponse<String> response = hub.start(agent, "dummy question");
		for (int i = 0; i < 100 && response.statusCode() == 429; i++) {
			ScriptedMcpServer.sleep(50);
			response = hub.start(agent, "dummy question");
		}
		return response;
	}

	private void awaitClosed() {
		for (int i = 0; i < 100 && remote.openSessions() > 0; i++) {
			ScriptedMcpServer.sleep(50);
		}
		assertThat(remote.openSessions()).isZero();
	}

}
