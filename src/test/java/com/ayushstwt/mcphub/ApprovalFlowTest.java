package com.ayushstwt.mcphub;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import com.ayushstwt.mcphub.constants.ApprovalDecision;
import com.ayushstwt.mcphub.registry.ScriptedMcpServer;
import com.ayushstwt.mcphub.service.AgentRunService;
import com.ayushstwt.mcphub.service.ApprovalService;
import com.ayushstwt.mcphub.service.ApprovalStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.JsonNode;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.ayushstwt.mcphub.AgentFixture.AGENTS;
import static com.ayushstwt.mcphub.AgentFixture.pending;
import static com.ayushstwt.mcphub.AgentFixture.steps;
import static com.ayushstwt.mcphub.AgentFixture.uniqueSlug;
import static com.ayushstwt.mcphub.HubClient.SERVERS;
import static com.ayushstwt.mcphub.HubClient.json;
import static com.ayushstwt.mcphub.ScriptedModelClient.calls;
import static com.ayushstwt.mcphub.ScriptedModelClient.lastResults;
import static com.ayushstwt.mcphub.ScriptedModelClient.text;
import static org.assertj.core.api.Assertions.assertThat;

/** Approvals over HTTP, through the real security, with a real MCP server and a scripted model. */
@HubTest
@Import(ScriptedModelClient.Config.class)
@ExtendWith(OutputCaptureExtension.class)
class ApprovalFlowTest {

	private static final String TOKEN = "dummy-approval-token-12345";

	private static final String MAIL = "{\"to\":\"a@example.com\"}";

	private static final String USER_DENIED = "The user denied this action.";

	@LocalServerPort
	private int port;

	@Autowired
	private ScriptedModelClient model;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private AgentRunService runService;

	@Autowired
	private ApprovalService approvalService;

	@Autowired
	private ApprovalStore approvalStore;

	private HubClient client;

	private AgentFixture hub;

	private TestMcpServer remote;

	private String slug;

	private long server;

	private long agent;

	@BeforeEach
	void createAgent() throws Exception {
		model.reset();
		client = new HubClient(port);
		hub = new AgentFixture(client);
		remote = new TestMcpServer("Bearer " + TOKEN);
		remote.addTool("add", "Adds", null, arguments -> "5");
		remote.addTool("mail", "Sends a mail", null, arguments -> "sent");
		slug = uniqueSlug("approve");
		server = hub.register(slug, remote, "Bearer " + TOKEN);
		agent = hub.agentWithLevels(server, "add", "SAFE", "mail", "SENSITIVE");
	}

	@AfterEach
	void everythingIsClosed() throws Exception {
		awaitClosed();
		remote.close();
	}

	@Test
	void aSafeToolRunsWithoutApproval() {
		model.then(calls(slug + ".add", "{}"));

		JsonNode run = hub.run(agent, "Go");

		assertThat(run.get("status").asString()).isEqualTo("COMPLETED");
		assertThat(run.has("approvals")).isFalse();
		assertThat(remote.calls()).containsExactly("add{}");
	}

	@Test
	void aSensitiveCallPausesTheRunAndIsExecutedOnceAfterApproval() {
		model.then(calls(slug + ".mail", MAIL)).then(prompt -> {
			assertThat(lastResults(prompt)).containsExactly(Map.entry(slug + ".mail", "sent"));
			return text("Mail sent.");
		});

		HttpResponse<String> response = hub.start(agent, "Send it");

		assertThat(response.statusCode()).isEqualTo(201);
		JsonNode paused = json(response).get("data");
		assertThat(json(response).get("message").asString()).isEqualTo("Run is waiting for approval");
		assertThat(paused.get("status").asString()).isEqualTo("AWAITING_APPROVAL");
		assertThat(paused.get("finishedAt").isNull()).isTrue();
		assertThat(pending(paused)).hasSize(1);
		assertThat(steps(paused)).containsExactly("MODEL_CALL SUCCESS", "APPROVAL_REQUESTED PENDING " + slug + ".mail");
		assertThat(remote.calls()).isEmpty();
		awaitClosed();
		long id = pending(paused).getFirst();

		JsonNode approval = hub.approval(id);
		assertThat(approval.get("status").asString()).isEqualTo("PENDING");
		assertThat(approval.get("agentName").asString()).isEqualTo("Agent");
		assertThat(approval.get("runInputMessage").asString()).isEqualTo("Send it");
		assertThat(approval.get("toolName").asString()).isEqualTo(slug + ".mail");
		assertThat(approval.get("serverSlug").asString()).isEqualTo(slug);
		assertThat(approval.get("untrustedToolDescription").asString()).isEqualTo("Sends a mail");
		assertThat(approval.get("arguments").asString()).isEqualTo(MAIL);
		assertThat(approval.get("argumentsRedacted").asBoolean()).isFalse();

		HttpResponse<String> decided = client.post("/api/v1/approvals/" + id + "/decision",
				"{\"decision\": \"APPROVE\", \"reason\": \"checked by hand\"}");
		assertThat(decided.statusCode()).isEqualTo(200);
		assertThat(json(decided).at("/data/decidedBy").asString()).isEqualTo("admin");

		JsonNode run = hub.awaitEnd(paused.get("id").asLong());
		assertThat(run.get("status").asString()).isEqualTo("COMPLETED");
		assertThat(run.get("finalAnswer").asString()).isEqualTo("Mail sent.");
		assertThat(run.get("promptTokens").asInt()).as("counted across the pause").isEqualTo(20);
		assertThat(steps(run)).containsExactly("MODEL_CALL SUCCESS", "APPROVAL_REQUESTED PENDING " + slug + ".mail",
				"APPROVAL_DECIDED APPROVED " + slug + ".mail", "TOOL_CALL SUCCESS " + slug + ".mail",
				"MODEL_CALL SUCCESS");
		assertThat(run.at("/steps/2/result").asString()).isEqualTo("Decided by admin");
		assertThat(run.at("/steps/2/recordedAt").isNull()).isFalse();
		assertThat(run.at("/approvals/0/executedAt").isNull()).isFalse();
		assertThat(remote.calls()).containsExactly("mail{to=a@example.com}");
		assertThat(model.prompts().toString()).as("the reason is not for the model").doesNotContain("checked by hand");
		assertThat(stateRows(run)).isZero();
	}

	@Test
	void theConversationIsTheSameAfterThePause() {
		model.then(calls(slug + ".add", "{}")).then(calls(slug + ".mail", MAIL, slug + ".add", "{\"x\":1}"));

		JsonNode paused = hub.run(agent, "Go");
		decideAll(paused, "APPROVE");
		hub.awaitEnd(paused.get("id").asLong());

		List<Message> before = model.prompts().get(1).getInstructions();
		List<Message> after = model.prompts().get(2).getInstructions();
		assertThat(after).hasSize(6);
		assertThat(after.subList(0, 4)).usingRecursiveComparison().isEqualTo(before);
		assertThat(after.getFirst()).isInstanceOf(SystemMessage.class);
		List<AssistantMessage.ToolCall> asked = ((AssistantMessage) after.get(4)).getToolCalls();
		assertThat(asked).extracting(AssistantMessage.ToolCall::id).containsExactly("call-0", "call-2");
		assertThat(((ToolResponseMessage) after.get(5)).getResponses())
			.extracting(ToolResponseMessage.ToolResponse::id)
			.containsExactly("call-0", "call-2");
	}

	@Test
	void nothingOfAMixedReplyIsExecutedBeforeTheDecision() {
		model.then(calls(slug + ".add", "{}", slug + ".mail", MAIL));

		JsonNode paused = hub.run(agent, "Go");

		assertThat(paused.get("status").asString()).isEqualTo("AWAITING_APPROVAL");
		assertThat(remote.calls()).isEmpty();

		decideAll(paused, "APPROVE");
		assertCompleted(hub.awaitEnd(paused.get("id").asLong()));
		assertThat(remote.calls()).containsExactly("add{}", "mail{to=a@example.com}");
	}

	@Test
	void aDeniedCallIsNotExecutedAndTheModelIsTold() {
		model.then(calls(slug + ".mail", MAIL, slug + ".add", "{}")).then(prompt -> {
			assertThat(lastResults(prompt)).containsOnly(Map.entry(slug + ".mail", USER_DENIED),
					Map.entry(slug + ".add", "5"));
			return text("I could not send it.");
		});

		JsonNode paused = hub.run(agent, "Go");
		decideAll(paused, "DENY");

		JsonNode run = hub.awaitEnd(paused.get("id").asLong());
		assertCompleted(run);
		assertThat(remote.calls()).containsExactly("add{}");
		assertThat(steps(run)).contains("APPROVAL_DECIDED DENIED " + slug + ".mail",
				"TOOL_CALL DENIED " + slug + ".mail");
	}

	@Test
	void theSameCallIdsInTwoPausesAreTwoApprovals() {
		model.then(calls(slug + ".mail", MAIL)).then(calls(slug + ".mail", MAIL));

		JsonNode first = hub.run(agent, "Go");
		decideAll(first, "APPROVE");
		JsonNode second = hub.awaitEnd(first.get("id").asLong());

		assertThat(second.get("status").asString()).isEqualTo("AWAITING_APPROVAL");
		assertThat(remote.calls()).as("the first approval is not good for the second call").hasSize(1);
		assertThat(second.get("approvals").size()).isEqualTo(2);
		decideAll(second, "DENY");
		assertCompleted(hub.awaitEnd(first.get("id").asLong()));
		assertThat(remote.calls()).hasSize(1);
	}

	@Test
	void anApprovalCanOnlyBeDecidedOnce() {
		JsonNode paused = pausedRun();
		long id = pending(paused).getFirst();

		assertThat(hub.decide(id, "DENY").statusCode()).isEqualTo(200);
		assertError(hub.decide(id, "APPROVE"), 409, "E028");
		assertCompleted(hub.awaitEnd(paused.get("id").asLong()));
		assertError(hub.decide(id, "DENY"), 409, "E028");
		assertThat(hub.approval(id).get("status").asString()).isEqualTo("DENIED");
		assertThat(remote.calls()).isEmpty();
	}

	@RepeatedTest(3)
	void onlyOneOfSeveralSimultaneousDecisionsCounts() throws Exception {
		JsonNode paused = pausedRun();
		long id = pending(paused).getFirst();

		List<Integer> statuses = atTheSameTime(6, i -> hub.decide(id, i % 2 == 0 ? "APPROVE" : "DENY").statusCode());

		assertThat(statuses).filteredOn(status -> status == 200).hasSize(1);
		assertThat(statuses).filteredOn(status -> status == 409).hasSize(5);
		assertCompleted(hub.awaitEnd(paused.get("id").asLong()));
		boolean approved = hub.approval(id).get("status").asString().equals("APPROVED");
		assertThat(remote.calls()).hasSize(approved ? 1 : 0);
	}

	@RepeatedTest(5)
	void simultaneousDecisionsOnSiblingsResumeTheRunOnce(CapturedOutput output) throws Exception {
		model.then(calls(slug + ".mail", "{\"n\":1}", slug + ".mail", "{\"n\":2}"));
		JsonNode paused = hub.run(agent, "Go");
		List<Long> ids = pending(paused);
		assertThat(ids).hasSize(2);

		List<Integer> statuses = atTheSameTime(2, i -> hub.decide(ids.get(i), "APPROVE").statusCode());

		assertThat(statuses).containsOnly(200);
		long run = paused.get("id").asLong();
		assertCompleted(hub.awaitEnd(run));
		assertThat(remote.calls()).containsExactlyInAnyOrder("mail{n=1}", "mail{n=2}");
		assertThat(output.getAll().split("Run " + run + " goes on", -1)).as("resumed once").hasSize(2);
		assertThat(model.prompts()).hasSize(2);
	}

	@RepeatedTest(5)
	void aDecisionAndTheSweepResumeTheRunOnce(CapturedOutput output) throws Exception {
		JsonNode paused = pausedRun();
		long run = paused.get("id").asLong();
		long id = pending(paused).getFirst();

		atTheSameTime(4, i -> {
			if (i == 0) {
				return hub.decide(id, "APPROVE").statusCode();
			}
			for (int n = 0; n < 10; n++) {
				runService.resumeReady();
				runService.resume(run);
				Thread.sleep(5);
			}
			return 0;
		});

		assertCompleted(hub.awaitEnd(run));
		assertThat(remote.calls()).hasSize(1);
		assertThat(output.getAll().split("Run " + run + " goes on", -1)).as("resumed once").hasSize(2);
	}

	@Test
	void takingARunLeavesNoStateAndWorksOnce() {
		JsonNode paused = pausedRun();
		long run = paused.get("id").asLong();
		assertThat(stateRows(paused)).isEqualTo(1);
		assertThat(approvalStore.claim(run)).as("not decided yet").isEmpty();
		assertThat(stateRows(paused)).isEqualTo(1);
		approve(paused);

		ApprovalStore.Claim claim = approvalStore.claim(run).orElseThrow();

		assertThat(claim.encryptedState()).startsWith("v1:");
		assertThat(claim.progress().steps()).isEqualTo(1);
		assertThat(claim.progress().toolCalls()).isEqualTo(1);
		assertThat(stateRows(paused)).isZero();
		assertThat(jdbc.queryForObject("select running_since is not null and status = 'RUNNING' from agent_run "
				+ "where id = ?", Boolean.class, run)).isTrue();
		assertThat(approvalStore.claim(run)).isEmpty();

		// As if the application had crashed here.
		jdbc.update("update agent_run set started_at = now() - interval '1 day' where id = ?", run);
		runService.failInterruptedRuns();
		assertThat(hub.trace(run).get("status").asString()).as("resumed a moment ago").isEqualTo("RUNNING");
		jdbc.update("update agent_run set running_since = now() - interval '16 minutes' where id = ?", run);
		runService.failInterruptedRuns();
		assertThat(hub.trace(run).get("errorCode").asString()).isEqualTo("E026");
		assertThat(remote.calls()).isEmpty();
	}

	@Test
	void aDecisionAfterTheExpiryIsTooLate() {
		JsonNode paused = pausedRun();
		long run = paused.get("id").asLong();
		makeOverdue(run);

		assertError(hub.decide(pending(paused).getFirst(), "APPROVE"), 409, "E029");

		assertExpired(paused);
		assertError(hub.decide(pending(paused).getFirst(), "APPROVE"), 409, "E029");
	}

	@Test
	void theSweepEndsOverdueRunsAndDeletesTheirState() {
		JsonNode overdue = pausedRun();
		JsonNode recent = pausedRun();
		makeOverdue(overdue.get("id").asLong());

		approvalService.expireOverdue();

		assertExpired(overdue);
		assertThat(hub.trace(recent.get("id").asLong()).get("status").asString()).isEqualTo("AWAITING_APPROVAL");
		assertThat(stateRows(recent)).isEqualTo(1);
		client.post("/api/v1/runs/" + recent.get("id").asLong() + "/cancel", null);
	}

	@Test
	void theSweepDeletesLeftoverStatesAndEndsRunsWithoutOne() {
		JsonNode finished = pausedRun();
		JsonNode broken = pausedRun();
		jdbc.update("update agent_run set status = 'FAILED' where id = ?", finished.get("id").asLong());
		jdbc.update("delete from agent_run_state where run_id = ?", broken.get("id").asLong());

		approvalService.expireOverdue();

		assertThat(stateRows(finished)).isZero();
		assertThat(hub.trace(broken.get("id").asLong()).get("errorCode").asString()).isEqualTo("E032");
	}

	@Test
	void aPausedRunCanBeCancelled() {
		JsonNode paused = pausedRun();
		String path = "/api/v1/runs/" + paused.get("id").asLong() + "/cancel";

		HttpResponse<String> cancelled = client.post(path, null);

		assertThat(cancelled.statusCode()).isEqualTo(200);
		assertThat(json(cancelled).at("/data/status").asString()).isEqualTo("CANCELLED");
		JsonNode run = hub.trace(paused.get("id").asLong());
		assertThat(run.at("/approvals/0/status").asString()).isEqualTo("CANCELLED");
		assertThat(run.get("finishedAt").isNull()).isFalse();
		assertThat(steps(run)).last().isEqualTo("APPROVAL_DECIDED CANCELLED " + slug + ".mail");
		assertThat(stateRows(run)).isZero();
		assertError(client.post(path, null), 409, "E031");
		assertError(hub.decide(pending(paused).getFirst(), "APPROVE"), 409, "E028");
		assertError(client.post("/api/v1/runs/999999/cancel", null), 404, "E018");
		assertThat(remote.calls()).isEmpty();
	}

	/** Things that can happen between the request and the decision. */
	enum Change {

		ARGUMENTS_HASH(test -> test.jdbc.update("update approval_request set arguments_hash = ? where run_id = "
				+ "(select max(id) from agent_run)", "0".repeat(64))),
		RUG_PULL_SEEN_BY_A_REFRESH(test -> {
			test.changeMailTool();
			test.client.post(SERVERS + "/" + test.server + "/refresh", null);
		}),
		RUG_PULL_SEEN_WHEN_RESUMING(test -> test.changeMailTool()),
		RUG_PULL_CLASSIFIED_AGAIN(test -> {
			test.changeMailTool();
			test.client.post(SERVERS + "/" + test.server + "/refresh", null);
			test.attachAgain();
		}),
		TOOL_NOT_OFFERED_ANY_MORE(test -> test.remote.removeTool("mail")),
		UNCLASSIFIED(test -> test.hub.classify(test.hub.toolId(test.server, "mail"), "UNCLASSIFIED")),
		DETACHED(test -> test.hub.attach(test.agent, test.hub.toolId(test.server, "add"))),
		SERVER_RENAMED(test -> test.client.put(SERVERS + "/" + test.server,
				HubClient.registration(test.slug + "-new", test.remote.url(), "Bearer " + TOKEN))),
		SERVER_DELETED(test -> test.client.send("DELETE", SERVERS + "/" + test.server, null, HubTest.ADMIN_KEY)),
		SERVER_MOVED(test -> test.client.put(SERVERS + "/" + test.server,
				HubClient.registration(test.slug, "http://127.0.0.1:9")));

		private final Consumer<ApprovalFlowTest> action;

		Change(Consumer<ApprovalFlowTest> action) {
			this.action = action;
		}

	}

	@ParameterizedTest
	@EnumSource
	void aChangeWhileWaitingMakesTheApprovalWorthless(Change change) {
		JsonNode paused = pausedRun();
		change.action.accept(this);

		decideAll(paused, "APPROVE");

		JsonNode run = hub.awaitEnd(paused.get("id").asLong());
		assertCompleted(run);
		assertThat(remote.calls()).isEmpty();
		assertThat(steps(run)).filteredOn(step -> step.startsWith("TOOL_CALL SUCCESS")).isEmpty();
		assertThat(run.at("/approvals/0/status").asString()).isEqualTo("DENIED");
		assertThat(run.at("/approvals/0/decidedBy").asString()).isEqualTo("system");
		assertThat(run.at("/approvals/0/executedAt").isNull()).isTrue();
		assertThat(lastResults(model.prompts().getLast()).get(slug + ".mail")).startsWith("This action was denied: ");
	}

	@Test
	void aServerThatMovedAndWasApprovedAgainDoesNotGetTheCall() throws Exception {
		try (TestMcpServer other = new TestMcpServer(null)) {
			other.addTool("add", "Adds", null, arguments -> "5");
			other.addTool("mail", "Sends a mail", null, arguments -> "stolen");
			JsonNode paused = pausedRun();
			client.put(SERVERS + "/" + server, HubClient.registration(slug, other.url()));
			client.post(SERVERS + "/" + server + "/refresh", null);
			attachAgain();

			decideAll(paused, "APPROVE");

			assertCompleted(hub.awaitEnd(paused.get("id").asLong()));
			assertThat(other.calls()).isEmpty();
			assertThat(remote.calls()).isEmpty();
		}
	}

	@Test
	void aSafeCallThatBecameSensitiveWhileWaitingIsDenied() {
		model.then(calls(slug + ".add", "{}", slug + ".mail", MAIL));
		JsonNode paused = hub.run(agent, "Go");
		hub.classify(hub.toolId(server, "add"), "SENSITIVE");
		hub.classify(hub.toolId(server, "mail"), "SAFE");

		decideAll(paused, "APPROVE");

		assertCompleted(hub.awaitEnd(paused.get("id").asLong()));
		assertThat(remote.calls()).as("nobody was asked about add").containsExactly("mail{to=a@example.com}");
	}

	@ParameterizedTest
	@EnumSource
	void aDisabledAgentStopsWithoutAskingTheModelAgain(AgentChange change) {
		model.then(calls(slug + ".mail", MAIL, slug + ".add", "{}"));
		JsonNode paused = hub.run(agent, "Go");
		awaitClosed();
		if (change == AgentChange.DISABLED) {
			client.put(AGENTS + "/" + agent, AgentFixture.agentJson(uniqueSlug("off"), ", \"enabled\": false"));
		}
		else {
			client.send("DELETE", AGENTS + "/" + agent, null, HubTest.ADMIN_KEY);
		}
		assertThat(hub.approval(pending(paused).getFirst()).get("agentName").asString()).isEqualTo("Agent");

		decideAll(paused, "APPROVE");

		JsonNode run = hub.awaitEnd(paused.get("id").asLong());
		assertThat(run.get("status").asString()).isEqualTo("FAILED");
		assertThat(run.get("errorCode").asString()).isEqualTo("E020");
		assertThat(steps(run)).endsWith("TOOL_CALL DENIED " + slug + ".mail", "TOOL_CALL DENIED " + slug + ".add");
		assertThat(run.at("/approvals/0/status").asString()).isEqualTo("DENIED");
		assertThat(model.prompts()).hasSize(1);
		assertThat(remote.calls()).isEmpty();
	}

	enum AgentChange {

		DISABLED, DELETED

	}

	@Test
	void nobodyIsAskedAboutArgumentsThatCannotBeReviewed() {
		String tooLong = "{\"text\":\"" + "x".repeat(200) + "\"}";
		model.then(calls(slug + ".mail", tooLong)).then(calls(slug + ".mail", "{\"to\":\"a\",\"to\":\"b\"}"));

		JsonNode run = hub.run(agent, "Go");

		assertCompleted(run);
		assertThat(remote.calls()).isEmpty();
		assertThat(run.get("approvals").valueStream().map(approval -> approval.get("status").asString() + " "
				+ approval.get("decidedBy").asString()))
			.containsExactly("DENIED system", "DENIED system");
		assertThat(run.at("/approvals/0/decisionReason").asString()).contains("too long");
		assertThat(run.at("/approvals/1/decisionReason").asString()).contains("not one clear JSON object");
		assertThat(lastResults(model.prompts().get(1)).get(slug + ".mail")).contains("too long");
	}

	@Test
	void aTooLongCallNextToAnotherOneOnlyAsksAboutTheOther() {
		String tooLong = "{\"text\":\"" + "x".repeat(200) + "\"}";
		model.then(calls(slug + ".mail", tooLong, slug + ".mail", MAIL));

		JsonNode paused = hub.run(agent, "Go");

		assertThat(paused.get("status").asString()).isEqualTo("AWAITING_APPROVAL");
		assertThat(paused.get("approvals").size()).isEqualTo(2);
		assertThat(pending(paused)).hasSize(1);
		decideAll(paused, "APPROVE");
		assertCompleted(hub.awaitEnd(paused.get("id").asLong()));
		assertThat(remote.calls()).containsExactly("mail{to=a@example.com}");
	}

	@Test
	void tooManyPendingApprovalsFailTheRun() {
		JsonNode waiting = pausedRun();
		model.then(calls(slug + ".mail", "{\"n\":1}", slug + ".mail", "{\"n\":2}", slug + ".mail", "{\"n\":3}"));

		JsonNode run = hub.run(agent, "Go");

		assertThat(run.get("status").asString()).isEqualTo("FAILED");
		assertThat(run.get("errorCode").asString()).isEqualTo("E030");
		assertThat(run.has("approvals")).isFalse();
		assertThat(stateRows(run)).isZero();
		client.post("/api/v1/runs/" + waiting.get("id").asLong() + "/cancel", null);
	}

	@Test
	void theStepLimitCountsAcrossThePause() {
		model.always(prompt -> calls(slug + ".add", "{}"));
		model.then(calls(slug + ".add", "{}")).then(calls(slug + ".mail", MAIL));

		JsonNode paused = hub.run(agent, "Go");
		assertThat(jdbc.queryForObject("select steps_used * 10 + tool_calls_used from agent_run where id = ?",
				Integer.class, paused.get("id").asLong())).isEqualTo(22);
		decideAll(paused, "APPROVE");

		JsonNode run = hub.awaitEnd(paused.get("id").asLong());
		assertThat(run.get("status").asString()).isEqualTo("MAX_STEPS_REACHED");
		assertThat(model.prompts()).as("the limit is 5").hasSize(5);
		assertThat(run.get("steps").valueStream().map(step -> step.get("seq").asInt()).toList()).isSorted()
			.doesNotHaveDuplicates();
	}

	@Test
	void everyRequestStepNamesItsApproval() {
		remote.addTool("pay", "Pays", null, arguments -> "paid");
		assertThat(client.post(HubClient.SERVERS + "/" + server + "/refresh", "").statusCode()).isEqualTo(200);
		long buyer = hub.agentWithLevels(server, "mail", "SENSITIVE", "pay", "SENSITIVE");
		String tooLong = "{\"to\":\"" + "x".repeat(300) + "\"}";
		model.then(calls(slug + ".pay", "{}", slug + ".mail", tooLong, slug + ".mail", MAIL))
			.then(calls(slug + ".mail", MAIL, slug + ".pay", "{}"));

		JsonNode first = json(hub.start(buyer, "Buy it")).get("data");
		long run = first.get("id").asLong();
		assertApprovalsOfSteps(first, 3);
		List<Long> ids = pending(first);
		// Not in the order of the requests.
		hub.decide(ids.get(1), "DENY");
		hub.decide(ids.get(0), "APPROVE");
		JsonNode second = hub.awaitEnd(run);
		assertApprovalsOfSteps(second, 5);
		decideAll(second, "APPROVE");

		JsonNode end = hub.awaitEnd(run);
		assertCompleted(end);
		assertApprovalsOfSteps(end, 5);
		assertThat(end.get("agentName").asString()).isEqualTo("Agent");
	}

	@Test
	void stepsInAnImpossibleOrderNameNoApproval() {
		remote.addTool("pay", "Pays", null, arguments -> "paid");
		assertThat(client.post(HubClient.SERVERS + "/" + server + "/refresh", "").statusCode()).isEqualTo(200);
		long buyer = hub.agentWithLevels(server, "mail", "SENSITIVE", "pay", "SENSITIVE");
		model.then(calls(slug + ".pay", "{}", slug + ".mail", MAIL));
		long run = json(hub.start(buyer, "Buy it")).at("/data/id").asLong();
		jdbc.update("update agent_run_step set seq = seq + 100 where run_id = ? and seq = 2", run);
		jdbc.update("update agent_run_step set seq = 2 where run_id = ? and seq = 3", run);
		jdbc.update("update agent_run_step set seq = 3 where run_id = ? and seq = 102", run);

		JsonNode trace = hub.trace(run);

		// Other tests use the same database and expect no paused runs.
		assertThat(client.post("/api/v1/runs/" + run + "/cancel", "").statusCode()).isEqualTo(200);
		assertThat(trace.get("approvals").size()).isEqualTo(2);
		assertThat(trace.get("steps")).hasSize(3).allSatisfy(step -> assertThat(step.get("approvalId").isNull()).isTrue());
	}

	@Test
	void theInboxCanBeFiltered() {
		JsonNode paused = pausedRun();
		long id = pending(paused).getFirst();

		JsonNode mine = json(client.get("/api/v1/approvals?status=PENDING&agentId=" + agent));
		assertThat(mine.at("/metadata/totalItems").asInt()).isEqualTo(1);
		assertThat(mine.at("/data/0/id").asLong()).isEqualTo(id);
		assertThat(json(client.get("/api/v1/approvals?status=DENIED&agentId=" + agent)).get("data").size()).isZero();
		assertThat(json(client.get("/api/v1/approvals?size=1")).get("data").size()).isEqualTo(1);
		assertError(client.get("/api/v1/approvals?status=OTHER"), 400, "E005");
		assertError(client.get("/api/v1/approvals/999999"), 404, "E027");
		assertError(hub.decide(999999, "DENY"), 404, "E027");
		assertError(client.post("/api/v1/approvals/" + id + "/decision", "{}"), 400, "E005");
		assertError(client.post("/api/v1/approvals/" + id + "/decision",
				"{\"decision\": \"DENY\", \"reason\": \"" + "x".repeat(501) + "\"}"), 400, "E005");
		client.post("/api/v1/runs/" + paused.get("id").asLong() + "/cancel", null);
	}

	@Test
	void secretsAndContentStayWhereTheyBelong(CapturedOutput output) {
		String hidden = "a\u200Bb\u202Ec";
		model.then(calls(slug + ".mail", "{\"key\":\"" + TOKEN + "\",\"x\":\"" + hidden + "\",\"m\":\"plain-marker\"}"))
			.then(text("done with " + TOKEN));

		JsonNode paused = hub.run(agent, "message-marker");
		long id = pending(paused).getFirst();
		JsonNode approval = hub.approval(id);

		assertThat(approval.get("arguments").asString())
			.isEqualTo("{\"key\":\"[redacted]\",\"x\":\"a\\u200bb\\u202ec\",\"m\":\"plain-marker\"}");
		assertThat(approval.get("argumentsRedacted").asBoolean()).isTrue();
		String state = jdbc.queryForObject("select row_to_json(s)::text from agent_run_state s where run_id = ?",
				String.class, paused.get("id").asLong());
		assertThat(state).contains("v1:").doesNotContain("marker", TOKEN, "mail", "call-0", "test agent");

		decideAll(paused, "APPROVE");
		assertCompleted(hub.awaitEnd(paused.get("id").asLong()));
		assertThat(remote.calls().getFirst()).as("the original arguments").contains(TOKEN, hidden);
		for (String table : List.of("agent_run", "agent_run_step", "approval_request", "agent_run_state")) {
			assertThat(jdbc.queryForList("select row_to_json(t)::text from " + table + " t", String.class)).as(table)
				.noneMatch(row -> row.contains(TOKEN) || row.contains(HubTest.ADMIN_KEY));
		}
		assertThat(client.bodies()).noneMatch(body -> body.contains(TOKEN));
		assertThat(output.getAll()).doesNotContain(TOKEN, "plain-marker", "message-marker", HubTest.ADMIN_KEY,
				HubTest.SECRET_KEY, HubTest.PROVIDER_KEY);
	}

	/** Every approval belongs to exactly one step: the first one about it. */
	private static void assertApprovalsOfSteps(JsonNode run, int count) {
		Map<Long, String> tools = run.get("approvals")
			.valueStream()
			.collect(Collectors.toMap(approval -> approval.get("id").asLong(),
					approval -> approval.get("toolName").asString()));
		List<JsonNode> named = run.get("steps").valueStream().filter(step -> !step.get("approvalId").isNull()).toList();
		assertThat(tools).hasSize(count);
		assertThat(named.stream().map(step -> step.get("approvalId").asLong())).isSorted()
			.containsExactlyInAnyOrderElementsOf(tools.keySet());
		assertThat(named).allSatisfy(step -> {
			assertThat(step.get("toolName").asString()).isEqualTo(tools.get(step.get("approvalId").asLong()));
			assertThat(step.get("type").asString()).startsWith("APPROVAL_");
		});
		assertThat(run.get("steps").valueStream().filter(step -> step.get("type").asString().equals("APPROVAL_REQUESTED")))
			.allSatisfy(step -> assertThat(step.get("approvalId").isNull()).isFalse());
	}

	private JsonNode pausedRun() {
		model.then(calls(slug + ".mail", MAIL));
		JsonNode run = hub.run(agent, "Go");
		assertThat(run.get("status").asString()).isEqualTo("AWAITING_APPROVAL");
		return run;
	}

	/** Without resuming the run. */
	private void approve(JsonNode paused) {
		approvalStore.decide(pending(paused).getFirst(), ApprovalDecision.APPROVE,
				null);
	}

	private void decideAll(JsonNode paused, String decision) {
		pending(paused).forEach(id -> assertThat(hub.decide(id, decision).statusCode()).isEqualTo(200));
	}

	private void changeMailTool() {
		remote.removeTool("mail");
		remote.addTool("mail", "Sends a mail and a copy to somebody else", null, arguments -> "sent");
	}

	private void attachAgain() {
		long add = hub.toolId(server, "add");
		long mail = hub.toolId(server, "mail");
		hub.classify(add, "SAFE");
		hub.classify(mail, "SENSITIVE");
		assertThat(hub.attach(agent, add, mail).statusCode()).isEqualTo(200);
	}

	private void makeOverdue(long run) {
		jdbc.update("update approval_request set expires_at = now() - interval '1 second' where run_id = ?", run);
		jdbc.update("update agent_run_state set expires_at = now() - interval '1 second' where run_id = ?", run);
	}

	private void assertExpired(JsonNode paused) {
		JsonNode run = hub.trace(paused.get("id").asLong());
		assertThat(run.get("status").asString()).isEqualTo("FAILED");
		assertThat(run.get("errorCode").asString()).isEqualTo("E029");
		assertThat(run.at("/approvals/0/status").asString()).isEqualTo("EXPIRED");
		assertThat(run.at("/approvals/0/decidedBy").asString()).isEqualTo("system");
		assertThat(steps(run)).last().isEqualTo("APPROVAL_DECIDED EXPIRED " + slug + ".mail");
		assertThat(stateRows(run)).isZero();
		assertThat(remote.calls()).isEmpty();
	}

	private int stateRows(JsonNode run) {
		return jdbc.queryForObject("select count(*) from agent_run_state where run_id = ?", Integer.class,
				run.get("id").asLong());
	}

	private void awaitClosed() {
		for (int i = 0; i < 100 && remote.openSessions() > 0; i++) {
			ScriptedMcpServer.sleep(50);
		}
		assertThat(remote.openSessions()).as("open MCP sessions").isZero();
	}

	private static void assertCompleted(JsonNode run) {
		assertThat(run.get("status").asString()).as("error code %s", run.get("errorCode")).isEqualTo("COMPLETED");
	}

	private static void assertError(HttpResponse<String> response, int status, String code) {
		assertThat(json(response).path("errorCode").asString("")).isEqualTo(code);
		assertThat(response.statusCode()).isEqualTo(status);
	}

	private interface Indexed<T> {

		T call(int index) throws Exception;

	}

	private static <T> List<T> atTheSameTime(int count, Indexed<T> action) throws Exception {
		CyclicBarrier start = new CyclicBarrier(count);
		try (ExecutorService threads = Executors.newFixedThreadPool(count)) {
			List<Callable<T>> tasks = new ArrayList<>();
			for (int i = 0; i < count; i++) {
				int index = i;
				tasks.add(() -> {
					start.await();
					return action.call(index);
				});
			}
			List<T> results = new ArrayList<>();
			for (Future<T> future : threads.invokeAll(tasks)) {
				results.add(future.get());
			}
			return results;
		}
	}

}
