package com.ayushstwt.mcphub.controller;

import java.time.LocalDate;
import java.util.List;

import com.ayushstwt.mcphub.dto.AgentAnalyticsResponse;
import com.ayushstwt.mcphub.dto.AnalyticsSummaryResponse;
import com.ayushstwt.mcphub.dto.ApiResponse;
import com.ayushstwt.mcphub.dto.DailyAnalyticsResponse;
import com.ayushstwt.mcphub.dto.ToolAnalyticsResponse;
import com.ayushstwt.mcphub.service.AnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Analytics", description = "Numbers about the runs that started in a range of UTC days. Without from and "
		+ "to, these are the last 7 days including today.")
@RestController
@RequestMapping("/api/v1/analytics")
@RequiredArgsConstructor
public class AnalyticsController {

	private static final String DATE = "uuuu-MM-dd";

	private static final String SUMMARY_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Summary retrieved",
			  "data": {
			    "from": "2026-01-09", "to": "2026-01-15", "runs": 40,
			    "runsByStatus": {"RUNNING": 1, "AWAITING_APPROVAL": 1, "COMPLETED": 30, "FAILED": 3,
			                     "TIMED_OUT": 1, "MAX_STEPS_REACHED": 1, "CANCELLED": 3},
			    "successRate": 0.8571, "runsWithMeasuredDuration": 37,
			    "averageDurationMs": 2140, "p95DurationMs": 6320,
			    "promptTokens": 12400, "completionTokens": 2160, "averageSteps": 2.4,
			    "toolCalls": 52, "toolErrors": 3, "toolDenied": 4,
			    "approvals": {"requested": 9, "approved": 3, "denied": 2, "deniedByHub": 1, "pending": 1,
			                  "expired": 0, "cancelled": 3, "medianWaitMs": 48000, "p95WaitMs": 410000},
			    "awaitingApprovalNow": 1,
			    "dataAvailableFrom": "2025-11-02T08:15:00Z"
			  },
			  "timestamp": "2026-01-15T10:16:00Z"
			}""";

	private static final String DAILY_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Daily numbers retrieved",
			  "data": [
			    {"date": "2026-01-14", "runs": 0, "completed": 0, "failed": 0, "promptTokens": 0,
			     "completionTokens": 0, "toolCalls": 0, "approvalsRequested": 0},
			    {"date": "2026-01-15", "runs": 12, "completed": 10, "failed": 1, "promptTokens": 3700,
			     "completionTokens": 640, "toolCalls": 15, "approvalsRequested": 2}
			  ],
			  "timestamp": "2026-01-15T10:16:00Z"
			}""";

	private static final String TOOLS_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Tools retrieved",
			  "data": [
			    {"tool": "calc.add", "calls": 40, "errors": 2, "denied": 0, "errorRate": 0.05,
			     "averageDurationMs": 35, "neededApproval": 0},
			    {"tool": "mail.send_email", "calls": 8, "errors": 1, "denied": 2, "errorRate": 0.1667,
			     "averageDurationMs": 120, "neededApproval": 9}
			  ],
			  "timestamp": "2026-01-15T10:16:00Z"
			}""";

	private static final String AGENTS_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Agents retrieved",
			  "data": [
			    {"agentId": 1, "agentName": "Mail agent", "runs": 20, "successRate": 0.8889, "averageSteps": 2.6,
			     "promptTokens": 6100, "completionTokens": 980, "approvalsRequested": 9,
			     "approvalDenialRate": 0.25}
			  ],
			  "timestamp": "2026-01-15T10:16:00Z"
			}""";

	private final AnalyticsService analyticsService;

	@Operation(summary = "Summarize the runs, tool calls and approvals",
			description = "Durations are active time, without the time a run waited for approvals.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Found",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(SUMMARY_EXAMPLE)))
	@GetMapping("/summary")
	public ResponseEntity<ApiResponse<AnalyticsSummaryResponse>> summary(
			@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate to) {
		return ResponseEntity.ok(ApiResponse.success("Summary retrieved", analyticsService.summary(from, to)));
	}

	@Operation(summary = "Get the numbers of each day", description = "One entry per UTC day, also for empty days.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Found",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(DAILY_EXAMPLE)))
	@GetMapping("/daily")
	public ResponseEntity<ApiResponse<List<DailyAnalyticsResponse>>> daily(
			@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate to) {
		return ResponseEntity.ok(ApiResponse.success("Daily numbers retrieved", analyticsService.daily(from, to)));
	}

	@Operation(summary = "Get the numbers of each tool", description = "Most calls first, then by name.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Found",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(TOOLS_EXAMPLE)))
	@GetMapping("/tools")
	public ResponseEntity<ApiResponse<List<ToolAnalyticsResponse>>> tools(
			@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate to,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
		return ResponseEntity.ok(ApiResponse.success("Tools retrieved", analyticsService.tools(from, to, limit)));
	}

	@Operation(summary = "Get the numbers of each agent",
			description = "Most runs first, then by id. Agents without runs in the range are left out.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Found",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(AGENTS_EXAMPLE)))
	@GetMapping("/agents")
	public ResponseEntity<ApiResponse<List<AgentAnalyticsResponse>>> agents(
			@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate to,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
		return ResponseEntity.ok(ApiResponse.success("Agents retrieved", analyticsService.agents(from, to, limit)));
	}

}
