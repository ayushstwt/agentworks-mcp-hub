package com.ayushstwt.mcphub.run;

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
import lombok.RequiredArgsConstructor;

/**
 * Saves each step of one run as soon as it is over. All texts are redacted and cut here. Once the
 * run is finished, every further step fails with {@link RunStoppedException}.
 */
@RequiredArgsConstructor
class RunTrace {

	private static final int MAX_NAME_LENGTH = 320;

	private static final String UNKNOWN_TOOL = "[unknown tool]";

	private static final String UNFINISHED = "The run ended before this call was finished";

	private final ReentrantLock lock = new ReentrantLock();

	private final AgentRunStore store;

	private final RunPlan plan;

	private final McpHubProperties.Runs limits;

	private int lastSeq;

	private Pending pending;

	private int promptTokens;

	private int completionTokens;

	private AgentRunResponse result;

	private record Pending(RunStepType type, Long toolId, String toolName, String arguments, long startedAt) {
	}

	void checkRunning() {
		locked(() -> {
		});
	}

	void beginModelCall() {
		locked(() -> pending = new Pending(RunStepType.MODEL_CALL, null, null, null, System.nanoTime()));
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
				result = store
					.finish(plan.runId(), status, stored(answer), error == null ? null : error.name(), promptTokens,
							completionTokens)
					.withFinalAnswer(plan.redactor().redact(answer));
			}
			return result;
		}
		finally {
			lock.unlock();
		}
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
