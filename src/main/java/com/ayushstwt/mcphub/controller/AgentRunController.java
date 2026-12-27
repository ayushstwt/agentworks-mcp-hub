package com.ayushstwt.mcphub.controller;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;

import com.ayushstwt.mcphub.constants.RunStatus;
import com.ayushstwt.mcphub.dto.AgentRunRequest;
import com.ayushstwt.mcphub.dto.AgentRunResponse;
import com.ayushstwt.mcphub.dto.ApiResponse;
import com.ayushstwt.mcphub.dto.PageMetadata;
import com.ayushstwt.mcphub.service.AgentRunService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Agent runs")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AgentRunController {

	private static final String DATE = "uuuu-MM-dd";

	private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "startedAt", "id");

	private static final String FINISHED_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Run finished with status COMPLETED",
			  "data": {
			    "id": 100, "agentId": 1, "agentName": "Assistant", "status": "COMPLETED",
			    "inputMessage": "What is 17 plus 25?", "finalAnswer": "17 plus 25 is 42.", "errorCode": null,
			    "promptTokens": 310, "completionTokens": 54,
			    "startedAt": "2026-01-15T10:15:30Z", "finishedAt": "2026-01-15T10:15:32Z",
			    "steps": [
			      {"seq": 1, "type": "MODEL_CALL", "toolId": null, "toolName": null,
			       "outcome": "SUCCESS", "durationMs": 640, "approvalId": null},
			      {"seq": 2, "type": "TOOL_CALL", "toolId": 10, "toolName": "calc.add",
			       "outcome": "SUCCESS", "durationMs": 35, "approvalId": null},
			      {"seq": 3, "type": "MODEL_CALL", "toolId": null, "toolName": null,
			       "outcome": "SUCCESS", "durationMs": 410, "approvalId": null}
			    ]
			  },
			  "timestamp": "2026-01-15T10:15:32Z"
			}""";

	private static final String TRACE_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Run retrieved",
			  "data": {
			    "id": 100, "agentId": 1, "agentName": "Assistant", "status": "COMPLETED",
			    "inputMessage": "What is 17 plus 25?", "finalAnswer": "17 plus 25 is 42.", "errorCode": null,
			    "promptTokens": 310, "completionTokens": 54,
			    "startedAt": "2026-01-15T10:15:30Z", "finishedAt": "2026-01-15T10:15:32Z",
			    "steps": [
			      {"seq": 1, "type": "MODEL_CALL", "toolId": null, "toolName": null,
			       "outcome": "SUCCESS", "durationMs": 640, "approvalId": null},
			      {"seq": 2, "type": "TOOL_CALL", "toolId": 10, "toolName": "calc.add",
			       "arguments": "{\\"a\\":17,\\"b\\":25}", "result": "42",
			       "outcome": "SUCCESS", "durationMs": 35, "approvalId": null},
			      {"seq": 3, "type": "MODEL_CALL", "toolId": null, "toolName": null,
			       "result": "17 plus 25 is 42.", "outcome": "SUCCESS", "durationMs": 410, "approvalId": null}
			    ]
			  },
			  "timestamp": "2026-01-15T10:16:00Z"
			}""";

	private static final String PAUSED_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Run is waiting for approval",
			  "data": {
			    "id": 100, "agentId": 1, "agentName": "Assistant", "status": "AWAITING_APPROVAL",
			    "inputMessage": "Mail the result to test@example.com", "finalAnswer": null, "errorCode": null,
			    "promptTokens": 210, "completionTokens": 31,
			    "startedAt": "2026-01-15T10:15:30Z", "finishedAt": null,
			    "steps": [
			      {"seq": 1, "type": "MODEL_CALL", "toolId": null, "toolName": null, "outcome": "SUCCESS",
			       "durationMs": 640, "recordedAt": "2026-01-15T10:15:31Z", "approvalId": null},
			      {"seq": 2, "type": "APPROVAL_REQUESTED", "toolId": 11, "toolName": "mail.send_email",
			       "outcome": "PENDING", "durationMs": 0, "recordedAt": "2026-01-15T10:15:31Z", "approvalId": 7}
			    ],
			    "pendingApprovalIds": [7],
			    "approvals": [
			      {"id": 7, "runId": 100, "agentId": 1, "status": "PENDING", "toolId": 11,
			       "toolName": "mail.send_email", "serverSlug": "mail",
			       "arguments": "{\\"to\\":\\"test@example.com\\"}", "argumentsRedacted": false,
			       "requestedAt": "2026-01-15T10:15:31Z", "expiresAt": "2026-01-15T10:45:31Z",
			       "decidedAt": null, "decidedBy": null, "decisionReason": null, "executedAt": null}
			    ]
			  },
			  "timestamp": "2026-01-15T10:15:31Z"
			}""";

	private static final String LIST_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Runs retrieved",
			  "data": [
			    {"id": 101, "agentId": 2, "agentName": "Mail agent", "status": "FAILED",
			     "inputMessage": "Mail the result to test@example.com", "finalAnswer": null, "errorCode": "E024",
			     "promptTokens": 0, "completionTokens": 0,
			     "startedAt": "2026-01-15T10:20:00Z", "finishedAt": "2026-01-15T10:20:01Z"},
			    {"id": 100, "agentId": 1, "agentName": "Calculator", "status": "COMPLETED",
			     "inputMessage": "What is 17 plus 25?", "finalAnswer": "17 plus 25 is 42.", "errorCode": null,
			     "promptTokens": 310, "completionTokens": 54,
			     "startedAt": "2026-01-15T10:15:30Z", "finishedAt": "2026-01-15T10:15:32Z"}
			  ],
			  "metadata": {"currentPage": 0, "pageSize": 20, "totalPages": 1, "totalItems": 2},
			  "timestamp": "2026-01-15T10:21:00Z"
			}""";

	private static final String BUSY_EXAMPLE = """
			{
			  "status": "error",
			  "message": "Too many runs at the same time, please retry later",
			  "errorCode": "E021",
			  "data": null,
			  "path": "/api/v1/agents/1/runs",
			  "timestamp": "2026-01-15T10:15:30Z"
			}""";

	private static final String UNAVAILABLE_EXAMPLE = """
			{
			  "status": "error",
			  "message": "The model provider is not available",
			  "errorCode": "E022",
			  "data": null,
			  "path": "/api/v1/agents/1/runs",
			  "timestamp": "2026-01-15T10:15:30Z"
			}""";

	private final AgentRunService runService;

	@Operation(summary = "Run an agent and wait for the result",
			description = "Once a run has started, the answer is always 201: check status and errorCode. The steps come "
					+ "without arguments and results, which are part of GET /api/v1/runs/{runId}. If the status is "
					+ "AWAITING_APPROVAL, the run goes on in the background once the approvals in "
					+ "pendingApprovalIds are decided.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "The run is over or paused",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = { @ExampleObject(name = "Finished", value = FINISHED_EXAMPLE),
							@ExampleObject(name = "Waiting for approval", value = PAUSED_EXAMPLE) }))
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Too many runs",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, examples = @ExampleObject(BUSY_EXAMPLE)))
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503",
			description = "No key or model is configured", content = @Content(
					mediaType = MediaType.APPLICATION_JSON_VALUE, examples = @ExampleObject(UNAVAILABLE_EXAMPLE)))
	@PostMapping("/agents/{id}/runs")
	public ResponseEntity<ApiResponse<AgentRunResponse>> run(@PathVariable Long id,
			@Valid @RequestBody AgentRunRequest request) {
		AgentRunResponse run = runService.run(id, request);
		return ResponseEntity.created(URI.create("/api/v1/runs/" + run.id()))
			.body(ApiResponse.success(run.status() == RunStatus.AWAITING_APPROVAL ? "Run is waiting for approval"
					: "Run finished with status " + run.status(), run));
	}

	@Operation(summary = "List the runs of an agent", description = "Newest first, without steps.")
	@GetMapping("/agents/{id}/runs")
	public ResponseEntity<ApiResponse<List<AgentRunResponse>>> list(@PathVariable Long id,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		Page<AgentRunResponse> result = runService.list(id,
				PageRequest.of(page, size, NEWEST_FIRST));
		return ResponseEntity
			.ok(ApiResponse.success("Runs retrieved", result.getContent(), PageMetadata.from(result)));
	}

	@Operation(summary = "List the runs of all agents",
			description = "Newest first, without steps. Also contains the runs of deleted agents. from and to are the "
					+ "UTC days on which the runs started, both included. Give both or neither.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Found",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(LIST_EXAMPLE)))
	@GetMapping("/runs")
	public ResponseEntity<ApiResponse<List<AgentRunResponse>>> search(
			@RequestParam(required = false) RunStatus status, @RequestParam(required = false) Long agentId,
			@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate to,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		Page<AgentRunResponse> result = runService.search(status, agentId, from, to,
				PageRequest.of(page, size, NEWEST_FIRST));
		return ResponseEntity
			.ok(ApiResponse.success("Runs retrieved", result.getContent(), PageMetadata.from(result)));
	}

	@Operation(summary = "Get a run with all its steps")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Found",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(TRACE_EXAMPLE)))
	@GetMapping("/runs/{runId}")
	public ResponseEntity<ApiResponse<AgentRunResponse>> get(@PathVariable Long runId) {
		return ResponseEntity.ok(ApiResponse.success("Run retrieved", runService.get(runId)));
	}

	@Operation(summary = "Cancel a run that waits for approval",
			description = "Its pending approvals are cancelled too. Fails with E031 for any other run.")
	@PostMapping("/runs/{runId}/cancel")
	public ResponseEntity<ApiResponse<AgentRunResponse>> cancel(@PathVariable Long runId) {
		return ResponseEntity.ok(ApiResponse.success("Run cancelled", runService.cancel(runId)));
	}

}
