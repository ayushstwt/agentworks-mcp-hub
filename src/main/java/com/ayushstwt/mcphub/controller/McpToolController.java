package com.ayushstwt.mcphub.controller;

import java.util.List;

import com.ayushstwt.mcphub.dto.ApiResponse;
import com.ayushstwt.mcphub.dto.McpToolResponse;
import com.ayushstwt.mcphub.dto.PageMetadata;
import com.ayushstwt.mcphub.service.McpToolService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Tool catalog")
@RestController
@RequestMapping("/api/v1/tools")
@RequiredArgsConstructor
public class McpToolController {

	private final McpToolService toolService;

	@Operation(summary = "List the tools of all servers")
	@GetMapping
	public ResponseEntity<ApiResponse<List<McpToolResponse>>> list(
			@Parameter(description = "Only tools of this server") @RequestParam(required = false) Long serverId,
			@Parameter(description = "Only tools whose name contains this text, ignoring case")
			@RequestParam(required = false) @Size(max = 255) String name,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		Page<McpToolResponse> result = toolService.search(serverId, name, PageRequest.of(page, size));
		return ResponseEntity
			.ok(ApiResponse.success("Tools retrieved", result.getContent(), PageMetadata.from(result)));
	}

}
