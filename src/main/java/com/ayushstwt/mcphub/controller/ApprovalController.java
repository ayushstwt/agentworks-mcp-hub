package com.ayushstwt.mcphub.controller;

import java.util.List;

import com.ayushstwt.mcphub.constants.ApprovalStatus;
import com.ayushstwt.mcphub.dto.ApiResponse;
import com.ayushstwt.mcphub.dto.ApprovalDecisionRequest;
import com.ayushstwt.mcphub.dto.ApprovalResponse;
import com.ayushstwt.mcphub.dto.PageMetadata;
import com.ayushstwt.mcphub.service.ApprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Approvals")
@RestController
@RequestMapping("/api/v1/approvals")
@RequiredArgsConstructor
public class ApprovalController {

	private static final String DETAILS_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Approval retrieved",
			  "data": {
			    "id": 7, "runId": 100, "agentId": 1, "status": "PENDING", "toolId": 11,
			    "toolName": "mail.send_email", "serverSlug": "mail",
			    "arguments": "{\\"to\\":\\"test@example.com\\",\\"body\\":\\"5\\"}", "argumentsRedacted": false,
			    "requestedAt": "2026-01-15T10:15:31Z", "expiresAt": "2026-01-15T10:45:31Z",
			    "decidedAt": null, "decidedBy": null, "decisionReason": null, "executedAt": null,
			    "agentName": "Mail agent", "runInputMessage": "Mail the result to test@example.com",
			    "untrustedToolDescription": "Sends an email"
			  },
			  "timestamp": "2026-01-15T10:16:00Z"
			}""";

	private static final String APPROVED_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Decision saved",
			  "data": {
			    "id": 7, "runId": 100, "agentId": 1, "status": "APPROVED", "toolId": 11,
			    "toolName": "mail.send_email", "serverSlug": "mail",
			    "arguments": "{\\"to\\":\\"test@example.com\\",\\"body\\":\\"5\\"}", "argumentsRedacted": false,
			    "requestedAt": "2026-01-15T10:15:31Z", "expiresAt": "2026-01-15T10:45:31Z",
			    "decidedAt": "2026-01-15T10:16:20Z", "decidedBy": "admin",
			    "decisionReason": "Recipient and text checked", "executedAt": null
			  },
			  "timestamp": "2026-01-15T10:16:20Z"
			}""";

	private static final String DECIDED_EXAMPLE = """
			{
			  "status": "error",
			  "message": "The approval was already decided or cancelled",
			  "errorCode": "E028",
			  "data": null,
			  "path": "/api/v1/approvals/7/decision",
			  "timestamp": "2026-01-15T10:17:00Z"
			}""";

	private final ApprovalService approvalService;

	@Operation(summary = "List the approvals",
			description = "Newest first, unless sort says otherwise. To see what is urgent, use "
			+ "status=PENDING with sort=expiresAt: without the status, the approvals that expired long ago come first.")
	@GetMapping
	public ResponseEntity<ApiResponse<List<ApprovalResponse>>> list(
			@RequestParam(required = false) ApprovalStatus status, @RequestParam(required = false) Long agentId,
			@Parameter(description = "requestedAt is newest first, expiresAt is the earliest expiry first. Without it, "
					+ "newest first", schema = @Schema(allowableValues = { "requestedAt", "expiresAt" }))
			@RequestParam(required = false)
			@Pattern(regexp = "requestedAt|expiresAt", message = "must be requestedAt or expiresAt") String sort,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		Page<ApprovalResponse> result = approvalService.list(status, agentId,
				PageRequest.of(page, size, orderOf(sort)));
		return ResponseEntity
			.ok(ApiResponse.success("Approvals retrieved", result.getContent(), PageMetadata.from(result)));
	}

	/** Approvals with the same time are in the order of their ids. */
	private static Sort orderOf(String sort) {
		return switch (sort) {
			case null -> Sort.by(Sort.Direction.DESC, "id");
			case "expiresAt" -> Sort.by(Sort.Direction.ASC, "expiresAt", "id");
			default -> Sort.by(Sort.Direction.DESC, "requestedAt", "id");
		};
	}

	@Operation(summary = "Get an approval with everything needed to decide",
			description = "Read the arguments before you approve: they were written by a model, which can be misled by "
					+ "texts it has read.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Found",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(DETAILS_EXAMPLE)))
	@GetMapping("/{id}")
	public ResponseEntity<ApiResponse<ApprovalResponse>> get(@PathVariable Long id) {
		return ResponseEntity.ok(ApiResponse.success("Approval retrieved", approvalService.get(id)));
	}

	@Operation(summary = "Approve or deny a tool call",
			description = "Can be done once. When nothing else of the run is pending, it goes on in the background: "
					+ "follow it with GET /api/v1/runs/{runId}.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "The decision is saved",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(APPROVED_EXAMPLE)))
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409",
			description = "Already decided or cancelled (E028), or expired (E029)",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(DECIDED_EXAMPLE)))
	@PostMapping("/{id}/decision")
	public ResponseEntity<ApiResponse<ApprovalResponse>> decide(@PathVariable Long id,
			@Valid @RequestBody ApprovalDecisionRequest request) {
		return ResponseEntity.ok(ApiResponse.success("Decision saved", approvalService.decide(id, request)));
	}

}
