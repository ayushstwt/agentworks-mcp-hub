package com.ayushstwt.mcphub.controller;

import com.ayushstwt.mcphub.config.McpHubProperties.Retention;
import com.ayushstwt.mcphub.dto.ApiResponse;
import com.ayushstwt.mcphub.dto.RetentionPreviewResponse;
import com.ayushstwt.mcphub.service.RetentionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Retention", description = "Deleting old runs")
@RestController
@RequestMapping("/api/v1/retention")
@RequiredArgsConstructor
public class RetentionController {

	private static final String PREVIEW_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Retention preview retrieved",
			  "data": {
			    "enabled": true, "runsDays": 90, "cutoff": "2026-01-15T00:00:00Z",
			    "runsToDelete": 1200, "stepsToDelete": 9600, "approvalsToDelete": 240,
			    "oldestRunStartedAt": "2025-11-02T08:15:00Z"
			  },
			  "timestamp": "2026-04-15T10:16:00Z"
			}""";

	private final RetentionService retentionService;

	@Operation(summary = "Count what retention would delete", description = "Deletes nothing. Counts everything that is "
			+ "due; a sweep that runs out of time deletes less and the next one goes on. With days, it counts for that "
			+ "setting instead of the configured one, even if retention is off.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Counted",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(PREVIEW_EXAMPLE)))
	@GetMapping("/preview")
	public ResponseEntity<ApiResponse<RetentionPreviewResponse>> preview(
			@Parameter(description = "Days that finished runs would be kept. Leave out for the configured setting",
					example = "90")
			@RequestParam(required = false) @Min(Retention.MIN_RUNS_DAYS) @Max(Retention.MAX_RUNS_DAYS) Integer days) {
		return ResponseEntity.ok(ApiResponse.success("Retention preview retrieved", retentionService.preview(days)));
	}

}
