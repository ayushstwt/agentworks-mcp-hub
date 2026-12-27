package com.ayushstwt.mcphub.dto;

import java.time.Instant;
import java.util.Map;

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
		Instant discoveredAt) {

	/** Needs the tool's server to be loaded. */
	public static McpToolResponse from(McpTool tool) {
		return new McpToolResponse(tool.getId(), tool.getServer().getId(),
				tool.getQualifiedName(), tool.getName(), tool.getTitle(), tool.getDescription(),
				tool.isDescriptionTruncated(), tool.getInputSchema(), tool.getRiskLevel(), tool.getDiscoveredAt());
	}

}
