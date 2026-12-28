package com.ayushstwt.mcphub.run;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.constants.RunStatus;
import com.ayushstwt.mcphub.constants.ToolResetReason;
import com.ayushstwt.mcphub.dto.AgentRunResponse;
import com.ayushstwt.mcphub.entity.McpServer;
import com.ayushstwt.mcphub.entity.McpTool;
import com.ayushstwt.mcphub.exception.BaseException;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.registry.DiscoveredTool;
import com.ayushstwt.mcphub.registry.DiscoveryResult;
import com.ayushstwt.mcphub.registry.McpConnectionException;
import com.ayushstwt.mcphub.registry.McpServerConnector;
import com.ayushstwt.mcphub.registry.McpSession;
import com.ayushstwt.mcphub.service.AgentRunStore;
import com.ayushstwt.mcphub.service.ApprovalStore;
import com.ayushstwt.mcphub.service.ApprovalStore.NewApproval;
import com.ayushstwt.mcphub.service.McpRegistryStore;
import lombok.extern.slf4j.Slf4j;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallConfirmationPolicy;
import org.springframework.ai.model.tool.ToolCallDecision;
import org.springframework.ai.model.tool.ToolCallDecisions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;

/**
 * Runs an agent: asks the model, decides about each tool call it wants, executes the allowed ones
 * and repeats until the model answers, a limit is reached or a call needs an approval. In the last
 * case nothing of the reply is executed and the run is paused. Must not run in a transaction.
 */
@Slf4j
@Component
public class AgentRunner {

	private static final String NOT_AVAILABLE = "This tool is not available";

	private static final String AGENT_DISABLED = "Not executed: the agent was disabled or deleted";

	private static final String TOO_LONG = "This action was denied: its arguments are too long to be reviewed";

	private static final String UNCLEAR = "This action was denied: its arguments are not one clear JSON object";

	private static final String STEP_LIMIT = "Not executed: the run reached its step limit";

	private static final String CALL_LIMIT = "Not executed: the run reached its tool call limit";

	private static final String CHANGED = "Withheld: the tool's definition changed since it was classified";

	private static final String NOT_OFFERED = "Withheld: the server does not offer the tool any more";

	private static final String UNUSABLE_NAME = "Withheld: models cannot use the tool's name";

	private static final Pattern CALL_ID = Pattern.compile("[\\w.:#-]{1,255}");

	/** Some models put their reasoning into the reply instead of a separate field. */
	private static final Pattern REASONING = Pattern.compile("(?s)\\A.*</think>|<think>.*\\z");

	private final AgentRunStore store;

	private final ApprovalStore approvals;

	private final McpRegistryStore registry;

	private final McpServerConnector connector;

	private final ModelClient modelClient;

	private final ToolCallConfirmationPolicy confirmationPolicy;

	private final RunStateCodec codec;

	private final McpHubProperties.Runs limits;

	private final int maxArgumentsChars;

	private final ToolCallingManager toolCallingManager;

	public AgentRunner(AgentRunStore store, ApprovalStore approvals, McpRegistryStore registry,
			McpServerConnector connector, ModelClient modelClient, ToolCallConfirmationPolicy confirmationPolicy,
			RunStateCodec codec, McpHubProperties properties) {
		this.store = store;
		this.approvals = approvals;
		this.codec = codec;
		this.maxArgumentsChars = properties.approvals().maxArgumentsChars();
		this.registry = registry;
		this.connector = connector;
		this.modelClient = modelClient;
		this.confirmationPolicy = confirmationPolicy;
		this.limits = properties.runs();
		// The limits are enforced in here, before anything of a reply is executed.
		this.toolCallingManager = ToolCallingManager.builder()
			.toolCallConfirmationPolicy(confirmationPolicy)
			.unlimitedCallsPerTool()
			.unlimitedTotalToolCalls()
			.build();
	}

	/**
	 * Starts a run or goes on with a paused one. Waits until it is over, paused, or its time is up. The
	 * time it has already used counts, the time it waited for approvals does not.
	 *
	 * @param onClosed called once all connections are closed, which can be after this has returned
	 */
	public AgentRunResponse run(RunPlan plan, Runnable onClosed) {
		long deadline = System.nanoTime() + limits.timeout().minusMillis(plan.progress().activeMs()).toNanos();
		RunTrace trace = new RunTrace(store, approvals, plan, limits);
		CompletableFuture<Void> done = new CompletableFuture<>();
		Interruptible interruptible = new Interruptible();
		Thread worker = Thread.ofVirtual().name("agent-run-" + plan.runId()).start(() -> {
			List<McpSession> sessions = new ArrayList<>();
			try {
				execute(plan, trace, sessions, deadline);
			}
			catch (Throwable ex) {
				try {
					end(plan, trace, ex);
				}
				catch (RuntimeException saving) {
					logUnexpected(plan, saving);
				}
			}
			finally {
				done.complete(null);
				interruptible.end();
				sessions.forEach(session -> close(session, plan));
				onClosed.run();
			}
		});
		try {
			done.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
			// Has no effect unless the result could not be saved.
			return trace.finish(RunStatus.FAILED, null, ErrorMessages.INTERNAL_ERROR);
		}
		catch (TimeoutException ex) {
			return stop(worker, interruptible, trace, RunStatus.TIMED_OUT, null);
		}
		catch (InterruptedException ex) {
			AgentRunResponse result = stop(worker, interruptible, trace, RunStatus.FAILED, ErrorMessages.E026);
			Thread.currentThread().interrupt();
			return result;
		}
		catch (ExecutionException ex) {
			throw new IllegalStateException("Cannot happen");
		}
	}

	/** Keeps a timeout from interrupting the worker while it closes the connections. */
	private static final class Interruptible {

		private boolean ended;

		synchronized void end() {
			ended = true;
		}

		synchronized void interrupt(Thread worker) {
			if (!ended) {
				worker.interrupt();
			}
		}

	}

	private static AgentRunResponse stop(Thread worker, Interruptible interruptible, RunTrace trace,
			RunStatus status, ErrorMessages error) {
		try {
			return trace.finish(status, null, error);
		}
		finally {
			interruptible.interrupt(worker);
		}
	}

	/** Exception messages can contain text of servers or models, so only their types are logged. */
	private static void end(RunPlan plan, RunTrace trace, Throwable ex) {
		switch (ex) {
			case RunStoppedException stopped -> {
			}
			case BaseException known -> trace.finish(RunStatus.FAILED, null, known.getErrorMessage());
			case McpConnectionException connection -> {
				log.warn("Run {} failed: {}", plan.runId(), connection.getProblem());
				trace.finish(RunStatus.FAILED, null, ErrorMessages.E025);
			}
			default -> {
				logUnexpected(plan, ex);
				trace.finish(RunStatus.FAILED, null, ErrorMessages.INTERNAL_ERROR);
			}
		}
	}

	private static void logUnexpected(RunPlan plan, Throwable ex) {
		StackTraceElement[] frames = ex.getStackTrace();
		log.error("Run {} failed unexpectedly: {} at {}", plan.runId(), ex.getClass().getName(),
				frames.length == 0 ? "unknown" : frames[0]);
	}

	private static void close(McpSession session, RunPlan plan) {
		try {
			session.close();
		}
		catch (RuntimeException ex) {
			log.warn("A connection of run {} did not close cleanly: {}", plan.runId(), ex.getClass().getSimpleName());
		}
	}

	private void execute(RunPlan plan, RunTrace trace, List<McpSession> sessions, long deadline) {
		ApprovalGate gate = new ApprovalGate(approvals, plan.runId(), plan.agentId());
		if (plan.isResumed()) {
			checkBeforeGoingOn(plan, trace);
		}
		Map<String, McpToolCallback> tools = connect(plan, trace, sessions, gate);
		ToolCallingChatOptions options = ToolCallingChatOptions.builder()
			.model(plan.state().model())
			.toolCallbacks(List.<ToolCallback>copyOf(tools.values()))
			.build();
		List<Message> messages = plan.isResumed() ? goOn(plan, tools, options, gate, trace)
				: plan.state().messages();
		while (true) {
			Prompt prompt = new Prompt(messages, options);
			ChatResponse response = askModel(prompt, trace, deadline);
			int stepSeq = trace.lastSeq();
			AssistantMessage reply = replyOf(response);
			List<AssistantMessage.ToolCall> wanted = reply.getToolCalls();
			if (wanted.isEmpty()) {
				trace.finish(RunStatus.COMPLETED, visibleText(reply), null);
				return;
			}
			int toolCalls = trace.addToolCalls(wanted.size());
			int maxSteps = plan.state().maxSteps();
			if (trace.steps() >= maxSteps || toolCalls > limits.maxToolCalls()) {
				String note = trace.steps() >= maxSteps ? STEP_LIMIT : CALL_LIMIT;
				wanted.forEach(call -> {
					McpToolCallback tool = tools.get(call.name());
					trace.denied(tool == null ? null : tool.tool().getId(), call.name(), call.arguments(), note);
				});
				trace.finish(RunStatus.MAX_STEPS_REACHED, null, null);
				return;
			}
			List<ReviewedCall> calls = review(plan, reply, tools);
			if (calls.stream().anyMatch(ReviewedCall::waitsForApproval)) {
				List<Message> conversation = new ArrayList<>(messages);
				conversation.add(reply);
				trace.pause(stepSeq, newApprovals(calls, tools, plan), codec.encode(new RunState(plan.runId(),
						plan.state().model(), maxSteps, stepSeq, conversation, calls)));
				return;
			}
			if (calls.stream().anyMatch(ReviewedCall::refusedWithoutAsking)) {
				trace.refused(stepSeq, newApprovals(calls, tools, plan));
			}
			messages = carryOut(plan, stepSeq, calls, tools, prompt, response, gate, trace);
		}
	}

	/** Nothing may happen for an agent that was disabled while the run waited, not even a connection. */
	private void checkBeforeGoingOn(RunPlan plan, RunTrace trace) {
		try {
			approvals.checkEnabled(plan.agentId());
		}
		catch (ServiceException ex) {
			denyAll(plan, plan.state().calls(), trace);
			throw ex;
		}
		modelClient.checkAvailable(plan.state().model());
	}

	/** Executes the calls that waited, as far as they were approved. Returns the conversation with the results. */
	private List<Message> goOn(RunPlan plan, Map<String, McpToolCallback> tools, ToolCallingChatOptions options,
			ApprovalGate gate, RunTrace trace) {
		RunState state = plan.state();
		AssistantMessage reply = (AssistantMessage) state.messages().getLast();
		Prompt prompt = new Prompt(state.messages().subList(0, state.messages().size() - 1), options);
		return carryOut(plan, state.stepSeq(), state.calls(), tools, prompt,
				new ChatResponse(List.of(new Generation(reply))), gate, trace);
	}

	/**
	 * Executes the calls that nothing speaks against. With decisions given, the manager does not ask
	 * the policy again, so all of them go through the gate first.
	 */
	private List<Message> carryOut(RunPlan plan, int stepSeq, List<ReviewedCall> calls,
			Map<String, McpToolCallback> tools, Prompt prompt, ChatResponse response, ApprovalGate gate,
			RunTrace trace) {
		ToolCallDecisions wanted = new ToolCallDecisions(calls.stream()
			.map(call -> call.refusal() == null ? ToolCallDecision.allow(call.key())
					: ToolCallDecision.deny(call.key(), call.refusal()))
			.toList());
		Map<String, Long> offered = tools.entrySet()
			.stream()
			.collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().tool().getId()));
		ToolCallDecisions decisions;
		try {
			decisions = gate.enforce(stepSeq, calls, wanted, offered);
		}
		catch (ServiceException ex) {
			denyAll(plan, calls, trace);
			throw ex;
		}
		for (ReviewedCall call : calls) {
			ToolCallDecision decision = decisions.decisionOn(call.key());
			if (!decision.allowed()) {
				trace.denied(call.toolId(), call.call().name(), call.call().arguments(), decision.denyMessage());
			}
		}
		return toolCallingManager.executeToolCalls(prompt, response, decisions).conversationHistory();
	}

	private void denyAll(RunPlan plan, List<ReviewedCall> calls, RunTrace trace) {
		approvals.revokeAll(plan.runId(), AGENT_DISABLED);
		calls.forEach(
				call -> trace.denied(call.toolId(), call.call().name(), call.call().arguments(), AGENT_DISABLED));
	}

	/** Looks at every call of a reply before any of them is executed, using the catalog as it is now. */
	private List<ReviewedCall> review(RunPlan plan, AssistantMessage reply, Map<String, McpToolCallback> tools) {
		Map<Long, McpTool> current = store.getUsableTools(plan.agentId())
			.stream()
			.collect(Collectors.toMap(McpTool::getId, Function.identity()));
		List<AssistantMessage.ToolCall> calls = reply.getToolCalls();
		List<String> keys = ToolCallDecisions.toolCallKeys(reply);
		List<ReviewedCall> reviewed = new ArrayList<>();
		for (int i = 0; i < calls.size(); i++) {
			AssistantMessage.ToolCall call = calls.get(i);
			// The id comes from the provider. If it cannot be stored, the position takes its place.
			String callId = CALL_ID.matcher(keys.get(i)).matches() ? keys.get(i)
					: ToolCallDecisions.POSITION_KEY_PREFIX + i;
			McpToolCallback tool = tools.get(call.name());
			ApprovalBinding binding = tool == null ? null : ApprovalBinding.of(tool.tool(), call.arguments());
			McpTool now = tool == null ? null : current.get(tool.tool().getId());
			if (now == null || !binding.fits(now)) {
				reviewed.add(new ReviewedCall(keys.get(i), callId, call, binding, false, NOT_AVAILABLE));
				continue;
			}
			boolean needsApproval = confirmationPolicy.requiresConfirmation(call,
					new CatalogToolMetadata(now.getRiskLevel()));
			reviewed.add(new ReviewedCall(keys.get(i), callId, call, binding, needsApproval,
					needsApproval ? problemWith(call.arguments()) : null));
		}
		return reviewed;
	}

	/** Nobody is asked to approve what they could not see in full or could misread. */
	private String problemWith(String arguments) {
		if (arguments != null && arguments.length() > maxArgumentsChars) {
			return TOO_LONG;
		}
		return ArgumentsDisplay.isClear(arguments) ? null : UNCLEAR;
	}

	private List<NewApproval> newApprovals(List<ReviewedCall> calls, Map<String, McpToolCallback> tools,
			RunPlan plan) {
		return calls.stream().filter(ReviewedCall::needsApproval).map(call -> {
			ArgumentsDisplay display = ArgumentsDisplay.of(call.call().arguments(), plan.redactor());
			String text = call.refusal() == null ? display.text()
					: display.text().substring(0, Math.min(display.text().length(), maxArgumentsChars));
			return new NewApproval(call.callId(), call.binding(), call.call().name(),
					tools.get(call.call().name()).tool().getServer().getSlug(), limits.storeContent() ? text : null,
					display.redacted(), call.refusal());
		}).toList();
	}

	/** Connects to the servers and returns the tools that are still what was classified, by qualified name. */
	private Map<String, McpToolCallback> connect(RunPlan plan, RunTrace trace, List<McpSession> sessions,
			ApprovalGate gate) {
		Map<String, McpToolCallback> usable = new LinkedHashMap<>();
		Map<McpServer, List<McpTool>> byServer = plan.tools()
			.stream()
			.collect(Collectors.groupingBy(McpTool::getServer, LinkedHashMap::new, Collectors.toList()));
		byServer.forEach((server, tools) -> {
			trace.checkRunning();
			McpSession session = connector.open(server);
			sessions.add(session);
			DiscoveryResult offered = session.readTools();
			Map<String, String> hashes = offered.tools()
				.stream()
				.collect(Collectors.toMap(DiscoveredTool::name, DiscoveredTool::definitionHash));
			Map<McpTool, String> withheld = new LinkedHashMap<>();
			for (McpTool tool : tools) {
				String hash = hashes.get(tool.getName());
				if (hash == null) {
					withheld.put(tool, NOT_OFFERED);
				}
				else if (!hash.equals(tool.getDefinitionHash())) {
					withheld.put(tool, CHANGED);
				}
				else if (!tool.hasUsableName()) {
					withheld.put(tool, UNUSABLE_NAME);
				}
				else {
					usable.put(tool.getQualifiedName(), new McpToolCallback(tool, session, trace, plan.redactor(), gate,
							limits.maxToolResultChars()));
				}
			}
			if (withheld.containsValue(CHANGED)) {
				saveChanges(server, offered);
			}
			withheld.forEach((tool, note) -> trace.denied(tool.getId(), tool.getQualifiedName(), null, note));
		});
		return usable;
	}

	/** Same as a refresh: resets the changed tools and takes them away from all agents. */
	private void saveChanges(McpServer server, DiscoveryResult offered) {
		try {
			registry.applyDiscovery(server, offered, ToolResetReason.DEFINITION_CHANGED_AT_RUN_START);
		}
		catch (BaseException | OptimisticLockingFailureException ex) {
			// The server was changed or refreshed in the meantime. This run goes without the tools anyway.
			log.info("Changed tools of server {} were not saved by this run", server.getId());
		}
	}

	private ChatResponse askModel(Prompt prompt, RunTrace trace, long deadline) {
		trace.beginModelCall();
		try {
			ChatResponse response = modelClient.call(prompt,
					Duration.ofNanos(Math.max(deadline - System.nanoTime(), 1_000_000)));
			AssistantMessage reply = replyOf(response);
			String text = visibleText(reply);
			if (reply.getToolCalls().isEmpty() && text.isEmpty()) {
				throw new ServiceException(ErrorMessages.E024);
			}
			if (response.getMetadata().getUsage() != null) {
				trace.addTokens(response.getMetadata().getUsage().getPromptTokens(),
						response.getMetadata().getUsage().getCompletionTokens());
			}
			trace.succeeded(text.isEmpty() ? null : text);
			return response;
		}
		catch (BaseException ex) {
			trace.failed(ex.getErrorMessage().getMessage());
			throw ex;
		}
	}

	/** The same choice as in the tool calling manager. */
	private static AssistantMessage replyOf(ChatResponse response) {
		List<AssistantMessage> replies = response.getResults().stream().map(Generation::getOutput).toList();
		return replies.stream()
			.filter(reply -> !reply.getToolCalls().isEmpty())
			.findFirst()
			.or(() -> replies.stream().findFirst())
			.orElseThrow(() -> new ServiceException(ErrorMessages.E024));
	}

	/** Never the reasoning, which Spring AI keeps apart from the text. */
	private static String visibleText(AssistantMessage reply) {
		return reply.getText() == null ? "" : REASONING.matcher(reply.getText()).replaceAll("").strip();
	}

}
