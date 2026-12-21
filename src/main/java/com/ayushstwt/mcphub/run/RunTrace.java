package com.ayushstwt.mcphub.run;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.constants.RunStatus;
import com.ayushstwt.mcphub.constants.RunStepType;
import com.ayushstwt.mcphub.constants.StepOutcome;
import com.ayushstwt.mcphub.dto.AgentRunResponse;
import com.ayushstwt.mcphub.service.AgentRunStore;
import com.ayushstwt.mcphub.service.AgentRunStore.NewStep;
import com.ayushstwt.mcphub.service.ApprovalStore;
import com.ayushstwt.mcphub.service.ApprovalStore.NewApproval;

/**
 * Saves each step of one run as soon as it is over. All texts are redacted and cut here. Once the
 * run is finished or paused, every further step fails with {@link RunStoppedException}.
 */
class RunTrace {

	private static final int MAX_NAME_LENGTH = 320;

	private static final String UNKNOWN_TOOL = "[unknown tool]";

	private static final String UNFINISHED = "The run ended before this call was finished";

	private final ReentrantLock lock = new ReentrantLock();

	private final AgentRunStore store;

	private final RunPlan plan;

	private final McpHubProperties.Runs limits;

	private final ApprovalStore approvals;

	private final long startedAt = System.nanoTime();

	private int lastSeq;

	private int steps;

	private int toolCalls;

	private Pending pending;

	private int promptTokens;

	private int completionTokens;

	private AgentRunResponse result;

	private record Pending(RunStepType type, Long toolId, String toolName, String arguments, long startedAt) {
	}

	RunTrace(AgentRunStore store, ApprovalStore approvals, RunPlan plan, McpHubProperties.Runs limits) {
		this.store = store;
		this.approvals = approvals;
		this.plan = plan;
		this.limits = limits;
		this.lastSeq = plan.lastSeq();
		this.steps = plan.progress().steps();
		this.toolCalls = plan.progress().toolCalls();
		this.promptTokens = plan.progress().promptTokens();
		this.completionTokens = plan.progress().completionTokens();
	}

	/** Model calls so far, including those before a pause. */
	int steps() {
		return steps;
	}

	/** Returns how many there are now, including those before a pause. */
	int addToolCalls(int count) {
		toolCalls += count;
		return toolCalls;
	}

	int lastSeq() {
		return lastSeq;
	}

	void checkRunning() {
		locked(() -> {
		});
	}

	void beginModelCall() {
		locked(() -> {
			steps++;
			pending = new Pending(RunStepType.MODEL_CALL, null, null, null, System.nanoTime());
		});
	}

	void beginToolCall(Long toolId, String toolName, String arguments) {
		locked(() -> pending = new Pending(RunStepType.TOOL_CALL, toolId, toolName, arguments, System.nanoTime()));
	}

	/** @param content text of the tool or the model, or null */
	void succeeded(String content) {
		locked(() -> savePending(StepOutcome.SUCCESS, stored(content)));
	}

	/** @param note a fixed text */
	void failed(String note) {
		locked(() -> savePending(StepOutcome.ERROR, note));
	}

	/**
	 * Records a tool call that was not executed.
	 *
	 * @param toolId null if the agent has no such tool; the name is then just text of the model
	 * @param note a fixed text
	 */
	void denied(Long toolId, String toolName, String arguments, String note) {
		locked(() -> {
			pending = new Pending(RunStepType.TOOL_CALL, toolId, toolName, arguments, System.nanoTime());
			savePending(StepOutcome.DENIED, note);
		});
	}

	void addTokens(Integer prompt, Integer completion) {
		locked(() -> {
			promptTokens += prompt == null ? 0 : prompt;
			completionTokens += completion == null ? 0 : completion;
		});
	}

	/** Records calls that the hub denies without asking anyone. */
	void refused(int stepSeq, List<NewApproval> refused) {
		locked(() -> lastSeq = approvals.addRefused(plan.runId(), stepSeq, refused, lastSeq));
	}

	/**
	 * Pauses the run. For this trace that is the end: every later {@link #finish} returns the paused
	 * run, and every further step fails.
	 */
	void pause(int stepSeq, List<NewApproval> requested, String encryptedState) {
		locked(() -> result = approvals.pause(plan.runId(), stepSeq, requested, encryptedState, progress(),
				lastSeq));
	}

	/**
	 * Ends the run. Only the first call has an effect, the others return its result.
	 *
	 * @param answer null if there is none
	 * @param error null if the status says enough
	 */
	AgentRunResponse finish(RunStatus status, String answer, ErrorMessages error) {
		lock.lock();
		try {
			if (result == null) {
				if (pending != null) {
					savePending(StepOutcome.ERROR, UNFINISHED);
				}
				AgentRunResponse finished = store.finish(plan.runId(), status, stored(answer),
						error == null ? null : error.name(), progress());
				result = finished.status() == status ? finished.withFinalAnswer(plan.redactor().redact(answer))
						: finished;
			}
			return result;
		}
		finally {
			lock.unlock();
		}
	}

	private RunProgress progress() {
		long activeMs = plan.progress().activeMs() + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
		return new RunProgress(steps, toolCalls, activeMs, promptTokens, completionTokens);
	}

	private void locked(Runnable action) {
		lock.lock();
		try {
			if (result != null) {
				throw new RunStoppedException();
			}
			action.run();
		}
		finally {
			lock.unlock();
		}
	}

	private void savePending(StepOutcome outcome, String text) {
		Pending step = pending;
		pending = null;
		long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - step.startedAt());
		boolean nameIsContent = step.type() == RunStepType.TOOL_CALL && step.toolId() == null;
		String name = nameIsContent && !limits.storeContent() ? UNKNOWN_TOOL
				: plan.redactor().redact(step.toolName(), MAX_NAME_LENGTH);
		store.addStep(plan.runId(), new NewStep(++lastSeq, step.type(), step.toolId(), name,
				stored(step.arguments()), text, outcome, millis));
	}

	private String stored(String content) {
		return limits.storeContent() ? plan.redactor().redact(content, limits.maxToolResultChars()) : null;
	}

}
