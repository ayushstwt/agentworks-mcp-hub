package com.ayushstwt.mcphub.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import com.ayushstwt.mcphub.constants.RunStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** Covers the runs that started in the range, with their steps and approvals. */
public record AnalyticsSummaryResponse(
		@Schema(example = "2026-01-09", description = "First UTC day") LocalDate from,
		@Schema(example = "2026-01-15", description = "Last UTC day, included") LocalDate to,
		@Schema(example = "40") long runs,
		@Schema(description = "Every status, also those without runs") Map<RunStatus, Long> runsByStatus,
		@Schema(nullable = true, example = "0.8571", description = "COMPLETED out of COMPLETED, FAILED, TIMED_OUT and "
				+ "MAX_STEPS_REACHED, from 0 to 1. Null if there are none")
		Double successRate,
		@Schema(example = "35", description = "Finished runs that the two durations cover")
		long runsWithMeasuredDuration,
		@Schema(nullable = true, example = "2140",
				description = "Active time, without waiting for approvals. Null if there is none")
		Long averageDurationMs,
		@Schema(nullable = true, example = "6320") Long p95DurationMs,
		@Schema(example = "12400", description = "Lower bound: failed model calls add nothing") long promptTokens,
		@Schema(example = "2160", description = "Lower bound: failed model calls add nothing") long completionTokens,
		@Schema(nullable = true, example = "2.4", description = "Model calls per finished run. Null if there are none")
		Double averageSteps,
		@Schema(example = "52") long toolCalls,
		@Schema(example = "3") long toolErrors,
		@Schema(example = "4", description = "Not executed") long toolDenied,
		ApprovalSummary approvals,
		@Schema(example = "1", description = "Paused runs right now. Ignores the date range")
		long awaitingApprovalNow,
		@Schema(nullable = true, example = "2025-11-02T08:15:00Z",
				description = "Start of the oldest run there is, UTC. Ignores the "
				+ "date range. Null if there are no runs")
		Instant dataAvailableFrom) {

	/** {@code requested} is the sum of approved, denied, pending, expired and cancelled. */
	public record ApprovalSummary(
			@Schema(example = "9") long requested,
			@Schema(example = "5") long approved,
			@Schema(example = "2", description = "By an admin or by the hub") long denied,
			@Schema(example = "1", description = "The part of denied that the hub decided") long deniedByHub,
			@Schema(example = "1") long pending,
			@Schema(example = "1") long expired,
			@Schema(example = "0") long cancelled,
			@Schema(nullable = true, example = "48000",
					description = "Until an admin approved or denied. Null if there is none")
			Long medianWaitMs,
			@Schema(nullable = true, example = "410000") Long p95WaitMs) {
	}

}
