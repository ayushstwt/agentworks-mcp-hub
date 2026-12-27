package com.ayushstwt.mcphub.dto;

import java.time.Instant;

import com.ayushstwt.mcphub.constants.RunStepType;
import com.ayushstwt.mcphub.constants.StepOutcome;
import com.ayushstwt.mcphub.entity.AgentRunStep;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/** Arguments and result are untrusted text, and left out in the answer to starting a run. */
public record AgentRunStepResponse(
		@Schema(example = "2") int seq,
		@Schema(example = "TOOL_CALL") RunStepType type,
		@Schema(nullable = true, example = "10", description = "Null for model calls and unknown tools") Long toolId,
		@Schema(nullable = true, example = "calc.add") String toolName,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(example = "{\"a\":17,\"b\":25}") String arguments,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(example = "42") String result,
		@Schema(example = "SUCCESS") StepOutcome outcome,
		@Schema(example = "35", description = "For a decision, the time it took") long durationMs,
		@Schema(description = "When the step was over") Instant recordedAt,
		@Schema(nullable = true, example = "7", description = "The approval that this step requested, or that the hub "
				+ "denied without asking. Null for all other steps, also for later decisions")
		Long approvalId) {

	public static AgentRunStepResponse from(AgentRunStep step, Long approvalId) {
		return new AgentRunStepResponse(step.getSeq(), step.getType(),
				step.getTool() == null ? null : step.getTool().getId(), step.getToolName(), step.getArguments(),
				step.getResult(), step.getOutcome(), step.getDurationMs(), step.getCreatedOn(), approvalId);
	}

	public AgentRunStepResponse withoutTexts() {
		return new AgentRunStepResponse(seq, type, toolId, toolName, null, null, outcome, durationMs, recordedAt,
				approvalId);
	}

	/** Leaves out all texts. */
	@Override
	public String toString() {
		return "AgentRunStepResponse[seq=" + seq + "]";
	}

}
