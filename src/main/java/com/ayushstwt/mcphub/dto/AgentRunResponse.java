package com.ayushstwt.mcphub.dto;

import java.time.Instant;
import java.util.List;

import com.ayushstwt.mcphub.constants.ApprovalStatus;
import com.ayushstwt.mcphub.constants.RunStatus;
import com.ayushstwt.mcphub.entity.AgentRun;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/** Texts are redacted, cut to the configured length, and null if content is not stored. */
public record AgentRunResponse(
		@Schema(example = "100") Long id,
		@Schema(example = "1") Long agentId,
		@Schema(example = "Calculator", description = "Also of a deleted agent") String agentName,
		@Schema(example = "COMPLETED") RunStatus status,
		@Schema(nullable = true, example = "What is 17 plus 25?") String inputMessage,
		@Schema(nullable = true, example = "17 plus 25 is 42.") String finalAnswer,
		@Schema(nullable = true, description = "Why the run failed, otherwise null") String errorCode,
		@Schema(example = "310") int promptTokens,
		@Schema(example = "54") int completionTokens,
		Instant startedAt,
		@Schema(nullable = true) Instant finishedAt,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "Not part of lists")
		List<AgentRunStepResponse> steps,
		@JsonInclude(JsonInclude.Include.NON_EMPTY)
		@Schema(description = "What has to be decided before the run goes on", example = "[7]")
		List<Long> pendingApprovalIds,
		@JsonInclude(JsonInclude.Include.NON_EMPTY)
		@Schema(description = "All approvals of the run. Not part of lists") List<ApprovalResponse> approvals) {

	public static AgentRunResponse from(AgentRun run, String agentName, List<AgentRunStepResponse> steps,
			List<ApprovalResponse> approvals) {
		List<Long> pending = approvals == null ? null
				: approvals.stream()
					.filter(approval -> approval.status() == ApprovalStatus.PENDING)
					.map(ApprovalResponse::id)
					.toList();
		return new AgentRunResponse(run.getId(), run.getAgent().getId(), agentName, run.getStatus(),
				run.getInputMessage(), run.getFinalAnswer(), run.getErrorCode(), run.getPromptTokens(),
				run.getCompletionTokens(), run.getStartedAt(), run.getFinishedAt(), steps, pending, approvals);
	}

	public AgentRunResponse withFinalAnswer(String answer) {
		return new AgentRunResponse(id, agentId, agentName, status, inputMessage, answer, errorCode, promptTokens,
				completionTokens, startedAt, finishedAt, steps, pendingApprovalIds, approvals);
	}

	/** Leaves out all texts. */
	@Override
	public String toString() {
		return "AgentRunResponse[id=" + id + ", status=" + status + "]";
	}

}
