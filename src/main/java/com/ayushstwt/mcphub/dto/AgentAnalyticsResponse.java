package com.ayushstwt.mcphub.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** The runs of one agent that started in the range, with their steps and approvals. */
public record AgentAnalyticsResponse(
		@Schema(example = "1") long agentId,
		@Schema(example = "Mail agent", description = "Also of a deleted agent") String agentName,
		@Schema(example = "20") long runs,
		@Schema(nullable = true, example = "0.8889", description = "As in the summary") Double successRate,
		@Schema(nullable = true, example = "2.6", description = "Model calls per finished run. Null if there are none")
		Double averageSteps,
		@Schema(example = "6100") long promptTokens,
		@Schema(example = "980") long completionTokens,
		@Schema(example = "9") long approvalsRequested,
		@Schema(nullable = true, example = "0.1667",
				description = "Denied out of what an admin approved or denied, from 0 to 1. "
				+ "Null if there is none")
		Double approvalDenialRate) {
}
