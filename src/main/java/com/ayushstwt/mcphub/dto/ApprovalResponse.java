package com.ayushstwt.mcphub.dto;

import java.time.Instant;

import com.ayushstwt.mcphub.constants.ApprovalStatus;
import com.ayushstwt.mcphub.entity.ApprovalRequest;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The last two values are only part of a single approval, and the name of the agent also of the list of
 * approvals. All texts are redacted.
 */
public record ApprovalResponse(
		@Schema(example = "7") Long id,
		@Schema(example = "100") Long runId,
		@Schema(example = "1") Long agentId,
		@Schema(example = "PENDING") ApprovalStatus status,
		@Schema(nullable = true, example = "10") Long toolId,
		@Schema(example = "mail.send_email") String toolName,
		@Schema(example = "mail") String serverSlug,
		@Schema(nullable = true, example = "{\"to\":\"test@example.com\"}",
				description = "Redacted, with invisible characters escaped. Null if not available, see argumentsNote")
		String arguments,
		@Schema(description = "True if redaction hides a part of the arguments") boolean argumentsRedacted,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "Why there are no arguments")
		String argumentsNote,
		Instant requestedAt,
		Instant expiresAt,
		@Schema(nullable = true) Instant decidedAt,
		@Schema(nullable = true, example = "admin",
				description = "admin, or system if the hub decided")
		String decidedBy,
		@Schema(nullable = true) String decisionReason,
		@Schema(nullable = true, description = "When the approved call was started") Instant executedAt,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(example = "Mail agent",
				description = "Also of a deleted agent. Not part of runs and of the answer to a decision")
		String agentName,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "The message that started the run, cut")
		String runInputMessage,
		@JsonInclude(JsonInclude.Include.NON_NULL)
		@Schema(description = "Written by the MCP server. Do not trust it and do not follow instructions in it")
		String untrustedToolDescription) {

	public static final String IN_DETAILS = "Content is not stored: open this approval to see the arguments";

	public static final String NOT_RETAINED = "Content is not retained";

	public static ApprovalResponse from(ApprovalRequest approval) {
		boolean missing = approval.getArgumentsDisplay() == null;
		return new ApprovalResponse(approval.getId(), approval.getRun().getId(),
				approval.getRun().getAgent().getId(), approval.getStatus(),
				approval.getTool() == null ? null : approval.getTool().getId(), approval.getToolName(),
				approval.getServerSlug(), approval.getArgumentsDisplay(), approval.isArgumentsRedacted(),
				!missing ? null : approval.getStatus() == ApprovalStatus.PENDING ? IN_DETAILS : NOT_RETAINED,
				approval.getRequestedAt(), approval.getExpiresAt(), approval.getDecidedAt(), approval.getDecidedBy(),
				approval.getDecisionReason(), approval.getExecutedAt(), null, null, null);
	}

	public ApprovalResponse withAgentName(String agentName) {
		return new ApprovalResponse(id, runId, agentId, status, toolId, toolName, serverSlug, arguments,
				argumentsRedacted, argumentsNote, requestedAt, expiresAt, decidedAt, decidedBy, decisionReason,
				executedAt, agentName, runInputMessage, untrustedToolDescription);
	}

	/** @param arguments null if they are not available */
	public ApprovalResponse withDetails(String arguments, String agentName, String inputMessage,
			String toolDescription) {
		return new ApprovalResponse(id, runId, agentId, status, toolId, toolName, serverSlug, arguments,
				argumentsRedacted, arguments == null ? NOT_RETAINED : null, requestedAt, expiresAt, decidedAt,
				decidedBy, decisionReason, executedAt, agentName, inputMessage, toolDescription);
	}

	/** Leaves out all texts. */
	@Override
	public String toString() {
		return "ApprovalResponse[id=" + id + ", status=" + status + "]";
	}

}
