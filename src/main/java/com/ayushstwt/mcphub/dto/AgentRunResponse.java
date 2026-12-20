package com.ayushstwt.mcphub.dto;

import java.time.Instant;
import java.util.List;

import com.ayushstwt.mcphub.constants.RunStatus;
import com.ayushstwt.mcphub.entity.AgentRun;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/** Texts are redacted, cut to the configured length, and null if content is not stored. */
public record AgentRunResponse(
		@Schema(example = "100") Long id,
		@Schema(example = "1") Long agentId,
		@Schema(example = "COMPLETED") RunStatus status,
		@Schema(example = "What is 17 plus 25?") String inputMessage,
		@Schema(example = "17 plus 25 is 42.") String finalAnswer,
		@Schema(description = "Why the run failed, otherwise null") String errorCode,
		@Schema(example = "310") int promptTokens,
		@Schema(example = "54") int completionTokens,
		Instant startedAt,
		Instant finishedAt,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "Not part of lists")
		List<AgentRunStepResponse> steps) {

	public static AgentRunResponse from(AgentRun run, List<AgentRunStepResponse> steps) {
		return new AgentRunResponse(run.getId(), run.getAgent().getId(), run.getStatus(), run.getInputMessage(),
				run.getFinalAnswer(), run.getErrorCode(), run.getPromptTokens(), run.getCompletionTokens(),
				run.getStartedAt(), run.getFinishedAt(), steps);
	}

	public AgentRunResponse withFinalAnswer(String answer) {
		return new AgentRunResponse(id, agentId, status, inputMessage, answer, errorCode, promptTokens,
				completionTokens, startedAt, finishedAt, steps);
	}

	/** Leaves out all texts. */
	@Override
	public String toString() {
		return "AgentRunResponse[id=" + id + ", status=" + status + "]";
	}

}
