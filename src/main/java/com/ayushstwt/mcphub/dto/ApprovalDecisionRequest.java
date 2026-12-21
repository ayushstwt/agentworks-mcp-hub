package com.ayushstwt.mcphub.dto;

import com.ayushstwt.mcphub.constants.ApprovalDecision;
import com.ayushstwt.mcphub.entity.ApprovalRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** @param reason only kept for the record; the model never sees it */
public record ApprovalDecisionRequest(
		@Schema(example = "APPROVE") @NotNull ApprovalDecision decision,
		@Schema(example = "Recipient and text checked") @Size(max = ApprovalRequest.MAX_REASON_LENGTH) String reason) {

	/** Leaves out the reason. */
	@Override
	public String toString() {
		return "ApprovalDecisionRequest[decision=" + decision + "]";
	}

}
