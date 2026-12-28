package com.ayushstwt.mcphub.controller;

import java.net.URI;
import java.util.List;

import com.ayushstwt.mcphub.dto.ApiResponse;
import com.ayushstwt.mcphub.dto.CreateMcpServerRequest;
import com.ayushstwt.mcphub.dto.McpServerResponse;
import com.ayushstwt.mcphub.dto.McpToolResponse;
import com.ayushstwt.mcphub.dto.PageMetadata;
import com.ayushstwt.mcphub.dto.UpdateMcpServerRequest;
import com.ayushstwt.mcphub.service.McpServerService;
import com.ayushstwt.mcphub.service.McpToolService;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "MCP servers")
@RestController
@RequestMapping(McpServerController.PATH)
@RequiredArgsConstructor
public class McpServerController {

	static final String PATH = "/api/v1/mcp-servers";

	private static final String CREATED_EXAMPLE = """
			{
			  "status": "success",
			  "message": "MCP server registered",
			  "data": {
			    "id": 1, "name": "Weather tools", "slug": "weather",
			    "baseUrl": "https://mcp.example.com", "endpointPath": "/mcp",
			    "transport": "STREAMABLE_HTTP", "protocol": "LEGACY",
			    "authHeaderName": "Authorization", "authSecretSet": true,
			    "status": "REACHABLE", "lastCheckedAt": "2026-01-15T10:15:30Z", "lastError": null,
			    "discoveryComplete": true, "toolCount": 2,
			    "createdOn": "2026-01-15T10:15:29Z", "updatedOn": "2026-01-15T10:15:30Z"
			  },
			  "timestamp": "2026-01-15T10:15:30Z"
			}""";

	private static final String INVALID_EXAMPLE = """
			{
			  "status": "error",
			  "message": "Validation failed",
			  "errorCode": "E005",
			  "data": null,
			  "errors": [{"field": "name", "message": "must not be blank"}],
			  "path": "/api/v1/mcp-servers",
			  "timestamp": "2026-01-15T10:15:30Z"
			}""";

	private static final String DUPLICATE_EXAMPLE = """
			{
			  "status": "error",
			  "message": "An MCP server with this name or slug already exists",
			  "errorCode": "E003",
			  "data": null,
			  "path": "/api/v1/mcp-servers",
			  "timestamp": "2026-01-15T10:15:30Z"
			}""";

	private final McpServerService serverService;

	private final McpToolService toolService;

	@Operation(summary = "Register a server and read its tools",
			description = "The server is saved even if it cannot be reached; check status and lastError.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Registered",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(CREATED_EXAMPLE)))
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid request",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(INVALID_EXAMPLE)))
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Duplicate name or slug",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(DUPLICATE_EXAMPLE)))
	@PostMapping
	public ResponseEntity<ApiResponse<McpServerResponse>> register(@Valid @RequestBody CreateMcpServerRequest request) {
		McpServerResponse created = serverService.register(request);
		return ResponseEntity.created(URI.create(PATH + "/" + created.id()))
			.body(ApiResponse.success("MCP server registered", created));
	}

	@Operation(summary = "List the registered servers")
	@GetMapping
	public ResponseEntity<ApiResponse<List<McpServerResponse>>> list(
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		Page<McpServerResponse> result = serverService.list(PageRequest.of(page, size, Sort.by("id")));
		return ResponseEntity
			.ok(ApiResponse.success("MCP servers retrieved", result.getContent(), PageMetadata.from(result)));
	}

	@Operation(summary = "Get a server")
	@GetMapping("/{id}")
	public ResponseEntity<ApiResponse<McpServerResponse>> get(@PathVariable Long id) {
		return ResponseEntity.ok(ApiResponse.success("MCP server retrieved", serverService.get(id)));
	}

	@Operation(summary = "Replace a server's settings",
			description = "Without authSecret the stored one is kept, unless baseUrl, endpointPath or authHeaderName "
					+ "change: then it is removed, and the tools have to be classified again after a refresh. Without "
					+ "authHeaderName header and secret are removed. Does not connect: refresh the server afterwards "
					+ "if its connection settings changed.")
	@PutMapping("/{id}")
	public ResponseEntity<ApiResponse<McpServerResponse>> update(@PathVariable Long id,
			@Valid @RequestBody UpdateMcpServerRequest request) {
		return ResponseEntity.ok(ApiResponse.success("MCP server updated", serverService.update(id, request)));
	}

	@Operation(summary = "Delete a server and its tools")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "204", description = "Deleted")
	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(@PathVariable Long id) {
		serverService.delete(id);
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "Read the server's tools again",
			description = "Missing tools are only removed from the catalog if the whole list could be read. Tools "
					+ "whose definition changed go back to UNCLASSIFIED, are taken away from all agents and are listed "
					+ "in resetTools.")
	@PostMapping("/{id}/refresh")
	public ResponseEntity<ApiResponse<McpServerResponse>> refresh(@PathVariable Long id) {
		return ResponseEntity.ok(ApiResponse.success("MCP server refreshed", serverService.refresh(id)));
	}

	@Operation(summary = "List the tools of a server")
	@GetMapping("/{id}/tools")
	public ResponseEntity<ApiResponse<List<McpToolResponse>>> tools(@PathVariable Long id,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		Page<McpToolResponse> result = toolService.listByServer(id, PageRequest.of(page, size));
		return ResponseEntity
			.ok(ApiResponse.success("Tools retrieved", result.getContent(), PageMetadata.from(result)));
	}

}
