package com.ayushstwt.mcphub.controller;

import java.util.List;

import com.ayushstwt.mcphub.dto.ApiResponse;
import com.ayushstwt.mcphub.dto.McpToolResponse;
import com.ayushstwt.mcphub.dto.PageMetadata;
import com.ayushstwt.mcphub.dto.ToolRiskRequest;
import com.ayushstwt.mcphub.service.McpToolService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Tool catalog")
@RestController
@RequestMapping("/api/v1/tools")
@RequiredArgsConstructor
public class McpToolController {

	private static final String CLASSIFIED_EXAMPLE = """
			{
			  "status": "success",
			  "message": "Tool classified",
			  "data": {
			    "id": 10, "serverId": 1, "qualifiedName": "calc.add", "name": "add", "title": null,
			    "description": "Adds two numbers", "descriptionTruncated": false,
			    "inputSchema": {"type": "object"}, "riskLevel": "SAFE",
			    "definitionHash": "3f1c9a5e7b2d4086a1c3e5f70918273645566778899aabbccddeeff001122334",
			    "discoveredAt": "2026-01-15T10:15:30Z", "removedAt": null, "resetAt": null, "resetReason": null
			  },
			  "timestamp": "2026-01-15T10:20:00Z"
			}""";

	private static final String CHANGED_EXAMPLE = """
			{
			  "status": "error",
			  "message": "The tool's definition is not the one that was reviewed, please read the tool again",
			  "errorCode": "E035",
			  "data": null,
			  "path": "/api/v1/tools/10/risk",
			  "timestamp": "2026-01-15T10:20:00Z"
			}""";

	private final McpToolService toolService;

	@Operation(summary = "List the tools of all servers")
	@GetMapping
	public ResponseEntity<ApiResponse<List<McpToolResponse>>> list(
			@Parameter(description = "Only tools of this server") @RequestParam(required = false) Long serverId,
			@Parameter(description = "Only tools whose name contains this text, ignoring case")
			@RequestParam(required = false) @Size(max = 255) String name,
			@Parameter(description = "Also tools that their server no longer offers. They have a removedAt")
			@RequestParam(defaultValue = "false") boolean includeRemoved,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		Page<McpToolResponse> result = toolService.search(serverId, name, includeRemoved,
				PageRequest.of(page, size));
		return ResponseEntity
			.ok(ApiResponse.success("Tools retrieved", result.getContent(), PageMetadata.from(result)));
	}

	@Operation(summary = "Set the risk level of a tool",
			description = "SAFE tools run without asking, SENSITIVE tools need an approval for every call. An "
					+ "UNCLASSIFIED tool is taken away from all agents. The level goes back to UNCLASSIFIED when the "
					+ "tool's definition or its server's address changes. Send the definitionHash of the tool as it was "
					+ "reviewed: if the definition is another one by now, nothing is changed. After a change of the "
					+ "address, refresh the server first.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Classified",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(CLASSIFIED_EXAMPLE)))
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409",
			description = "The definitionHash is not the current one, or there is none until the server is refreshed "
					+ "(E035)",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(CHANGED_EXAMPLE)))
	@PutMapping("/{toolId}/risk")
	public ResponseEntity<ApiResponse<McpToolResponse>> classify(@PathVariable Long toolId,
			@Valid @RequestBody ToolRiskRequest request) {
		return ResponseEntity
			.ok(ApiResponse.success("Tool classified",
					toolService.classify(toolId, request.riskLevel(), request.definitionHash())));
	}

}
