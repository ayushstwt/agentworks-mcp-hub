package com.ayushstwt.mcphub.run;

import com.ayushstwt.mcphub.entity.AgentRun;

/**
 * What a run has used so far.
 *
 * @param steps model calls
 * @param activeMs without the time it waited for approvals
 */
public record RunProgress(int steps, int toolCalls, long activeMs, int promptTokens, int completionTokens) {

	static final RunProgress NONE = new RunProgress(0, 0, 0, 0, 0);

	public static RunProgress of(AgentRun run) {
		return new RunProgress(run.getStepsUsed(), run.getToolCallsUsed(), run.getActiveMs(), run.getPromptTokens(),
				run.getCompletionTokens());
	}

	public void applyTo(AgentRun run) {
		run.setStepsUsed(steps);
		run.setToolCallsUsed(toolCalls);
		run.setActiveMs(activeMs);
		run.setPromptTokens(promptTokens);
		run.setCompletionTokens(completionTokens);
	}

}
