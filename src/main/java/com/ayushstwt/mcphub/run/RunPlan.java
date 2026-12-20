package com.ayushstwt.mcphub.run;

import java.util.List;

import com.ayushstwt.mcphub.entity.McpTool;

/**
 * Everything a run needs to know about its agent.
 *
 * @param model null for the default
 * @param tools the tools the agent may use, with their servers loaded
 */
public record RunPlan(Long runId, String systemPrompt, String model, int maxSteps, String message,
		List<McpTool> tools, Redactor redactor) {

	/** Leaves out all texts. */
	@Override
	public String toString() {
		return "RunPlan[runId=" + runId + "]";
	}

}
