package com.ayushstwt.mcphub.dto;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

/** The runs that started on one UTC day, with their steps and approvals. */
public record DailyAnalyticsResponse(
		@Schema(example = "2026-01-15") LocalDate date,
		@Schema(example = "12") long runs,
		@Schema(example = "10") long completed,
		@Schema(example = "1", description = "FAILED, TIMED_OUT and MAX_STEPS_REACHED") long failed,
		@Schema(example = "3700") long promptTokens,
		@Schema(example = "640") long completionTokens,
		@Schema(example = "15") long toolCalls,
		@Schema(example = "2") long approvalsRequested) {
}
