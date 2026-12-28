package com.ayushstwt.mcphub.controller;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.dto.ApiResponse;
import com.ayushstwt.mcphub.dto.LimitsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Limits", description = "What this hub is configured to accept")
@RestController
@RequestMapping("/api/v1/limits")
@RequiredArgsConstructor
public class LimitsController {

	private static final String LIMITS_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Limits retrieved",
			  "data": {
			    "runMessageChars": {"configured": 8000, "ceiling": 32000},
			    "runSteps": {"configured": 8, "ceiling": 25},
			    "dateRangeDays": {"configured": 90, "ceiling": 366}
			  },
			  "timestamp": "2026-01-15T10:20:00Z"
			}""";

	private final McpHubProperties properties;

	@Operation(summary = "Get the configurable limits", description = "All other limits of requests are fixed and part "
			+ "of this document.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "The limits",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(LIMITS_EXAMPLE)))
	@GetMapping
	public ResponseEntity<ApiResponse<LimitsResponse>> limits() {
		return ResponseEntity.ok(ApiResponse.success("Limits retrieved", LimitsResponse.from(properties)));
	}

}
