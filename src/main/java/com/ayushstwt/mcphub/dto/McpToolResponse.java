package com.ayushstwt.mcphub.dto;

import java.time.Instant;
import java.util.Map;

import com.ayushstwt.mcphub.constants.ToolResetReason;
import com.ayushstwt.mcphub.constants.ToolRiskLevel;
import com.ayushstwt.mcphub.entity.McpTool;
import io.swagger.v3.oas.annotations.media.Schema;

/** Title, description and schema come from the remote server and are untrusted. */
public record McpToolResponse(
		@Schema(example = "10") Long id,
		@Schema(example = "1") Long serverId,
		@Schema(example = "weather.get_forecast") String qualifiedName,
		@Schema(example = "get_forecast") String name,
		@Schema(nullable = true, example = "Get forecast") String title,
		@Schema(nullable = true, example = "Returns the forecast for a city") String description,
		@Schema(example = "false") boolean descriptionTruncated,
		@Schema(example = "{\"type\":\"object\",\"properties\":{\"city\":{\"type\":\"string\"}}}")
		Map<String, Object> inputSchema,
		@Schema(example = "UNCLASSIFIED", description = "UNCLASSIFIED tools cannot be given to an agent")
		ToolRiskLevel riskLevel,
		@Schema(nullable = true, example = ToolRiskRequest.HASH_EXAMPLE,
				description = "SHA-256 of the full description, the input schema and the behaviour hints, but not of the "
						+ "title. Needed to classify the tool. Null until the server is refreshed, if its address "
						+ "changed or the tool was found by an early version")
		String definitionHash,
		Instant discoveredAt,
		@Schema(nullable = true, example = "2026-01-20T08:00:00Z",
				description = "When the server stopped offering the tool, or null while it is offered")
		Instant removedAt,
		@Schema(nullable = true, example = "2026-01-18T09:30:00Z",
				description = "When the hub set the classified tool back to UNCLASSIFIED. Null if it never did or the "
						+ "tool was classified since")
		Instant resetAt,
		@Schema(nullable = true, example = "DEFINITION_CHANGED", description = "Why. Null exactly if resetAt is null")
		ToolResetReason resetReason) {

	/** Needs the tool's server to be loaded. */
	public static McpToolResponse from(McpTool tool) {
		return new McpToolResponse(tool.getId(), tool.getServer().getId(),
				tool.getQualifiedName(), tool.getName(), tool.getTitle(), tool.getDescription(),
				tool.isDescriptionTruncated(), tool.getInputSchema(), tool.getRiskLevel(),
				tool.getDefinitionHash(), tool.getDiscoveredAt(), tool.getRemovedAt(), tool.getResetAt(),
				tool.getResetReason());
	}

}
