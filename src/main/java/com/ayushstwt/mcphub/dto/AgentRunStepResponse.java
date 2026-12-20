package com.ayushstwt.mcphub.dto;

import com.ayushstwt.mcphub.constants.RunStepType;
import com.ayushstwt.mcphub.constants.StepOutcome;
import com.ayushstwt.mcphub.entity.AgentRunStep;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/** Arguments and result are untrusted text, and left out in the answer to starting a run. */
public record AgentRunStepResponse(
		@Schema(example = "2") int seq,
		@Schema(example = "TOOL_CALL") RunStepType type,
		@Schema(example = "10", description = "Null for model calls and unknown tools") Long toolId,
		@Schema(example = "calc.add") String toolName,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(example = "{\"a\":17,\"b\":25}") String arguments,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(example = "42") String result,
		@Schema(example = "SUCCESS") StepOutcome outcome,
		@Schema(example = "35") long durationMs) {

	public static AgentRunStepResponse from(AgentRunStep step) {
		return new AgentRunStepResponse(step.getSeq(), step.getType(),
				step.getTool() == null ? null : step.getTool().getId(), step.getToolName(), step.getArguments(),
				step.getResult(), step.getOutcome(), step.getDurationMs());
	}

	public AgentRunStepResponse withoutTexts() {
		return new AgentRunStepResponse(seq, type, toolId, toolName, null, null, outcome, durationMs);
	}

	/** Leaves out all texts. */
	@Override
	public String toString() {
		return "AgentRunStepResponse[seq=" + seq + "]";
	}

}
