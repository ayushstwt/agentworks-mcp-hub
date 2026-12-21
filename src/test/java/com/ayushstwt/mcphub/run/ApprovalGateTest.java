package com.ayushstwt.mcphub.run;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.ayushstwt.mcphub.HubTest;
import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ToolRiskLevel;
import com.ayushstwt.mcphub.entity.McpTool;
import com.ayushstwt.mcphub.registry.DiscoveryResult;
import com.ayushstwt.mcphub.registry.McpSession;
import com.ayushstwt.mcphub.service.AgentRunStore;
import com.ayushstwt.mcphub.service.ApprovalStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallDecision;
import org.springframework.ai.model.tool.ToolCallDecisions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Both layers of the gate, each on its own, with the real database behind them. */
@HubTest
class ApprovalGateTest {

	private static final AtomicInteger COUNTER = new AtomicInteger();

	private static final String ARGUMENTS = "{\"to\":\"a\"}";

	private static final int STEP = 1;

	private static final ToolCallDecisions FAKE_ALLOW = ToolCallDecisions.of(ToolCallDecision.allow("c1"));

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ApprovalStore approvals;

	@Autowired
	private AgentRunStore runs;

	@Autowired
	private McpHubProperties properties;

	private long agent;

	private long run;

	private McpTool tool;

	private ApprovalGate gate;

	private final AtomicInteger executed = new AtomicInteger();

	@BeforeEach
	void createRun() {
		String slug = "gate-" + COUNTER.incrementAndGet();
		long server = insert("mcp_server", "version, name, slug, base_url, transport, protocol, status, discovery_complete",
				"0, '" + slug + "', '" + slug + "', 'http://127.0.0.1:1', 'STREAMABLE_HTTP', 'LEGACY', 'REACHABLE', true");
		long toolId = insert("mcp_tool", "server_id, name, description, description_truncated, input_schema, "
				+ "discovered_at, risk_level, definition_hash",
				server + ", 'mail', 'd', false, '{\"type\":\"object\"}', now(), 'SENSITIVE', '" + "d".repeat(64) + "'");
		agent = insert("agent", "name, slug, system_prompt, enabled", "'a', '" + slug + "', 'p', true");
		insert("agent_tool", "agent_id, tool_id", agent + ", " + toolId);
		run = runs.create(agent, null);
		tool = runs.getUsableTools(agent).getFirst();
		assertThat(tool.getRiskLevel()).isEqualTo(ToolRiskLevel.SENSITIVE);
		gate = new ApprovalGate(approvals, run, agent);
	}

	@Test
	void theFirstLayerRefusesAFakeAllow() {
		assertThat(enforce(ARGUMENTS).allowed()).as("no approval at all").isFalse();

		long approval = insertApproval("PENDING", ARGUMENTS, STEP);
		assertThat(enforce(ARGUMENTS).allowed()).as("still pending").isFalse();
		for (String status : List.of("DENIED", "EXPIRED", "CANCELLED")) {
			jdbc.update("update approval_request set status = ? where id = ?", status, approval);
			assertThat(enforce(ARGUMENTS).allowed()).as(status).isFalse();
		}
		assertThat(gate.redeem(tool.getId(), ARGUMENTS)).as("and no permit is left behind").isNotNull();
	}

	@Test
	void theFirstLayerRefusesTheApprovalOfAnotherCall() {
		insertApproval("APPROVED", ARGUMENTS, STEP + 1);
		assertThat(enforce(ARGUMENTS).allowed()).as("another reply").isFalse();

		insertApproval("APPROVED", ARGUMENTS, STEP);
		assertThat(enforce("{\"to\":\"b\"}").allowed()).as("other arguments").isFalse();
		assertThat(jdbc.queryForObject("select status from approval_request where run_id = ? and step_seq = ?",
				String.class, run, STEP)).as("worthless from now on").isEqualTo("DENIED");
	}

	@Test
	void theSecondLayerRefusesAFakeAllow() {
		// Bypasses the first layer: this is what Spring AI does with any ALLOW it gets.
		assertThat(execute()).startsWith("This action was denied");
		assertThat(executed).hasValue(0);

		insertApproval("APPROVED", ARGUMENTS, STEP);
		assertThat(execute()).as("even an approval needs a permit").startsWith("This action was denied");
		assertThat(executed).hasValue(0);
	}

	@Test
	void aPermitIsGoodForOneCall() {
		insertApproval("APPROVED", ARGUMENTS, STEP);

		assertThat(enforce(ARGUMENTS).allowed()).isTrue();
		assertThat(gate.redeem(tool.getId(), "{\"to\":\"b\"}")).as("other arguments").isNotNull();
		assertThat(execute()).isEqualTo("sent");
		assertThat(execute()).startsWith("This action was denied");
		assertThat(executed).hasValue(1);

		assertThat(enforce(ARGUMENTS).allowed()).as("the approval is used up").isFalse();
		assertThat(jdbc.queryForObject("select status from approval_request where run_id = ?", String.class, run))
			.as("the record of the executed call stays")
			.isEqualTo("APPROVED");
	}

	@Test
	void anApprovalIsUsedOnceEvenByTwoGates() {
		insertApproval("APPROVED", ARGUMENTS, STEP);
		ApprovalGate other = new ApprovalGate(approvals, run, agent);
		assertThat(enforce(ARGUMENTS).allowed()).isTrue();
		assertThat(other.enforce(STEP, List.of(call(ARGUMENTS)), FAKE_ALLOW, offered()).decisionOn("c1").allowed())
			.isTrue();

		assertThat(gate.redeem(tool.getId(), ARGUMENTS)).isNull();
		assertThat(other.redeem(tool.getId(), ARGUMENTS)).isNotNull();
	}

	@Test
	void aPermitDoesNotSurviveAChangeOfTheTool() {
		insertApproval("APPROVED", ARGUMENTS, STEP);
		assertThat(enforce(ARGUMENTS).allowed()).isTrue();
		jdbc.update("update mcp_tool set definition_hash = ? where id = ?", "e".repeat(64), tool.getId());

		assertThat(gate.redeem(tool.getId(), ARGUMENTS)).contains("tool was changed");
	}

	@Test
	void thePolicyOnlyTrustsTheCatalog() {
		CatalogConfirmationPolicy policy = new CatalogConfirmationPolicy();
		ToolCall call = new ToolCall("c1", "function", "x", "{}");

		assertThat(policy.requiresConfirmation(call, new CatalogToolMetadata(ToolRiskLevel.SAFE))).isFalse();
		assertThat(policy.requiresConfirmation(call, new CatalogToolMetadata(ToolRiskLevel.SENSITIVE))).isTrue();
		assertThat(policy.requiresConfirmation(call, new CatalogToolMetadata(ToolRiskLevel.UNCLASSIFIED))).isTrue();
		assertThat(policy.requiresConfirmation(call, null)).isTrue();
		assertThat(policy.requiresConfirmation(call, ToolMetadata.builder().build())).isTrue();
	}

	private ToolCallDecision enforce(String arguments) {
		return gate.enforce(STEP, List.of(call(arguments)), FAKE_ALLOW, offered()).decisionOn("c1");
	}

	private Map<String, Long> offered() {
		return Map.of(tool.getQualifiedName(), tool.getId());
	}

	private ReviewedCall call(String arguments) {
		return new ReviewedCall("c1", "c1", new ToolCall("c1", "function", tool.getQualifiedName(), arguments),
				ApprovalBinding.of(tool, arguments), true, null);
	}

	/** Gives Spring AI a bare ALLOW and returns what the model would see. */
	private String execute() {
		RunPlan plan = RunPlan.start(run, agent, "p", null, 5, "m", List.of(tool), new Redactor(List.of()));
		int lastSeq = jdbc.queryForObject("select coalesce(max(seq), 0) from agent_run_step where run_id = ?",
				Integer.class, run);
		RunPlan current = new RunPlan(run, agent, plan.state(), plan.tools(), plan.redactor(), plan.progress(), lastSeq);
		RunTrace trace = new RunTrace(runs, approvals, current, properties.runs());
		McpToolCallback callback = new McpToolCallback(tool, new CountingSession(), trace, plan.redactor(), gate, 100);
		AssistantMessage reply = AssistantMessage.builder().toolCalls(List.of(call(ARGUMENTS).call())).build();
		Prompt prompt = new Prompt(List.of(new UserMessage("m")),
				ToolCallingChatOptions.builder().toolCallbacks(List.of(callback)).build());
		return ((ToolResponseMessage) ToolCallingManager.builder()
			.toolCallConfirmationPolicy(new CatalogConfirmationPolicy())
			.build()
			.executeToolCalls(prompt, new ChatResponse(List.of(new Generation(reply))), FAKE_ALLOW)
			.conversationHistory()
			.getLast()).getResponses().getFirst().responseData();
	}

	private long insertApproval(String status, String arguments, int step) {
		ApprovalBinding binding = ApprovalBinding.of(tool, arguments);
		return insert("approval_request", "version, run_id, step_seq, tool_call_id, tool_id, tool_name, server_slug, "
				+ "definition_hash, destination_hash, arguments_hash, arguments_redacted, status, requested_at, expires_at",
				"0, " + run + ", " + step + ", 'c1', " + tool.getId() + ", 'x', 'x', '" + binding.definitionHash()
						+ "', '" + binding.destinationHash() + "', '" + binding.argumentsHash() + "', false, '" + status
						+ "', now(), now() + interval '1 hour'");
	}

	private long insert(String table, String columns, String values) {
		return jdbc.queryForObject("insert into " + table + " (created_on, updated_on, is_active, is_deleted, " + columns
				+ ") values (now(), now(), true, false, " + values + ") returning id", Long.class);
	}

	private final class CountingSession implements McpSession {

		@Override
		public DiscoveryResult readTools() {
			throw new UnsupportedOperationException();
		}

		@Override
		public ToolResult callTool(String name, Map<String, Object> arguments) {
			executed.incrementAndGet();
			return new ToolResult(false, "sent");
		}

		@Override
		public void close() {
		}

	}

}
