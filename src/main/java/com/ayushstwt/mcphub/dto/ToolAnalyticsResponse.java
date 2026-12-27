package com.ayushstwt.mcphub.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** What the runs that started in the range did with one tool. */
public record ToolAnalyticsResponse(
		@Schema(example = "mail.send_email", description = "As it was called at that time. All names that were not a "
				+ "tool of the agent are together in [unknown tool]")
		String tool,
		@Schema(example = "8") long calls,
		@Schema(example = "1") long errors,
		@Schema(example = "2", description = "Not executed") long denied,
		@Schema(nullable = true, example = "0.1667",
				description = "Errors out of the executed calls, from 0 to 1. Null if there are none")
		Double errorRate,
		@Schema(nullable = true, example = "120",
				description = "Of the executed calls. Null if there are none")
		Long averageDurationMs,
		@Schema(example = "9", description = "Can be more than calls, because a call that was never decided has no step")
		long neededApproval) {
}
