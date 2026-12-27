package com.ayushstwt.mcphub.dto;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

/** What retention would delete now. Without retention, the cutoff is null and there is nothing to delete. */
public record RetentionPreviewResponse(
		@Schema(example = "true") boolean enabled,
		@Schema(example = "90", description = "0 keeps all runs") int runsDays,
		@Schema(example = "2026-01-15T00:00:00Z", description = "Runs that finished before this are deleted, UTC")
		Instant cutoff,
		@Schema(example = "1200", description = "Everything that is due. One sweep can delete less")
		long runsToDelete,
		@Schema(example = "9600") long stepsToDelete,
		@Schema(example = "240") long approvalsToDelete,
		@Schema(example = "2025-11-02T08:15:00Z", description = "Start of the oldest run there is now, of any status. "
				+ "Null if there are no runs")
		Instant oldestRunStartedAt) {
}
