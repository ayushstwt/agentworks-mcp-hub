package com.ayushstwt.mcphub.controller;

import java.net.URI;
import java.util.List;

import com.ayushstwt.mcphub.dto.AgentRequest;
import com.ayushstwt.mcphub.dto.AgentResponse;
import com.ayushstwt.mcphub.dto.AgentToolsRequest;
import com.ayushstwt.mcphub.dto.ApiResponse;
import com.ayushstwt.mcphub.dto.PageMetadata;
import com.ayushstwt.mcphub.service.AgentService;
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

@Tag(name = "Agents")
@RestController
@RequestMapping(AgentController.PATH)
@RequiredArgsConstructor
public class AgentController {

	static final String PATH = "/api/v1/agents";

	private static final String AGENT = """
			  "data": {
			    "id": 1, "name": "Calculator", "slug": "calculator",
			    "description": "Answers arithmetic questions",
			    "systemPrompt": "You solve arithmetic questions. Always use the tools to calculate.",
			    "model": null, "maxSteps": 5, "enabled": true,
			    "tools": [{"id": 10, "qualifiedName": "calc.add", "offered": true}],
			    "createdOn": "2026-01-15T10:15:30Z", "updatedOn": "2026-01-15T10:15:30Z"
			  },
			  "timestamp": "2026-01-15T10:15:30Z"
			}""";

	private static final String CREATED_EXAMPLE = "{\n  \"status\": \"success\",\n  \"message\": \"Agent created\",\n"
			+ AGENT;

	private static final String TOOLS_EXAMPLE = "{\n  \"status\": \"success\",\n"
			+ "  \"message\": \"Agent tools replaced\",\n" + AGENT;

	private static final String DUPLICATE_EXAMPLE = """
			{
			  "status": "error",
			  "message": "An agent with this slug already exists",
			  "errorCode": "E016",
			  "data": null,
			  "path": "/api/v1/agents",
			  "timestamp": "2026-01-15T10:15:30Z"
			}""";

	private static final String REJECTED_EXAMPLE = """
			{
			  "status": "error",
			  "message": "Some tools cannot be given to an agent, see errors",
			  "errorCode": "E019",
			  "data": null,
			  "errors": [
			    {"field": "11", "message": "is UNCLASSIFIED, only SAFE tools can be used"},
			    {"field": "12", "message": "is SENSITIVE and would need approval, which comes in a later phase"}
			  ],
			  "path": "/api/v1/agents/1/tools",
			  "timestamp": "2026-01-15T10:15:30Z"
			}""";

	private final AgentService agentService;

	@Operation(summary = "Create an agent", description = "It has no tools until they are set.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Created",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(CREATED_EXAMPLE)))
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Duplicate slug",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(DUPLICATE_EXAMPLE)))
	@PostMapping
	public ResponseEntity<ApiResponse<AgentResponse>> create(@Valid @RequestBody AgentRequest request) {
		AgentResponse created = agentService.create(request);
		return ResponseEntity.created(URI.create(PATH + "/" + created.id()))
			.body(ApiResponse.success("Agent created", created));
	}

	@Operation(summary = "List the agents")
	@GetMapping
	public ResponseEntity<ApiResponse<List<AgentResponse>>> list(
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		Page<AgentResponse> result = agentService.list(PageRequest.of(page, size, Sort.by("id")));
		return ResponseEntity
			.ok(ApiResponse.success("Agents retrieved", result.getContent(), PageMetadata.from(result)));
	}

	@Operation(summary = "Get an agent")
	@GetMapping("/{id}")
	public ResponseEntity<ApiResponse<AgentResponse>> get(@PathVariable Long id) {
		return ResponseEntity.ok(ApiResponse.success("Agent retrieved", agentService.get(id)));
	}

	@Operation(summary = "Replace an agent's settings", description = "The tools stay as they are.")
	@PutMapping("/{id}")
	public ResponseEntity<ApiResponse<AgentResponse>> update(@PathVariable Long id,
			@Valid @RequestBody AgentRequest request) {
		return ResponseEntity.ok(ApiResponse.success("Agent updated", agentService.update(id, request)));
	}

	@Operation(summary = "Delete an agent", description = "Its runs can still be read by their id.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "204", description = "Deleted")
	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(@PathVariable Long id) {
		agentService.delete(id);
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "Replace the tools an agent may use",
			description = "Only SAFE tools that their server still offers are accepted. If one tool is rejected, "
					+ "nothing changes, and errors has the id of each rejected tool in field.")
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Replaced",
			useReturnTypeSchema = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(TOOLS_EXAMPLE)))
	@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Tools not usable",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					examples = @ExampleObject(REJECTED_EXAMPLE)))
	@PutMapping("/{id}/tools")
	public ResponseEntity<ApiResponse<AgentResponse>> replaceTools(@PathVariable Long id,
			@Valid @RequestBody AgentToolsRequest request) {
		return ResponseEntity
			.ok(ApiResponse.success("Agent tools replaced", agentService.replaceTools(id, request.toolIds())));
	}

}
