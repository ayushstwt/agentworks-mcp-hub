package com.ayushstwt.mcphub.dto;

import java.time.Instant;
import java.util.List;

import com.ayushstwt.mcphub.constants.McpProtocol;
import com.ayushstwt.mcphub.constants.McpServerStatus;
import com.ayushstwt.mcphub.constants.McpTransportType;
import com.ayushstwt.mcphub.entity.McpServer;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

public record McpServerResponse(
		@Schema(example = "1") Long id,
		@Schema(example = "Weather tools") String name,
		@Schema(example = "weather") String slug,
		@Schema(example = "https://mcp.example.com") String baseUrl,
		@Schema(example = "/mcp") String endpointPath,
		McpTransportType transport,
		@Schema(example = "LEGACY") McpProtocol protocol,
		@Schema(nullable = true, example = "Authorization") String authHeaderName,
		@Schema(example = "true", description = "Whether a secret is stored") boolean authSecretSet,
		@Schema(example = "REACHABLE") McpServerStatus status,
		@Schema(nullable = true) Instant lastCheckedAt,
		@Schema(nullable = true,
				description = "Why the last check failed or was incomplete, otherwise null")
		String lastError,
		@Schema(example = "true", description = "Whether the last check read all tools") boolean discoveryComplete,
		@Schema(example = "2") long toolCount,
		@JsonInclude(JsonInclude.Include.NON_EMPTY)
		@Schema(example = "[\"weather.get_forecast\"]", description = "Tools that this request set back to "
				+ "UNCLASSIFIED and took away from all agents. Left out if there are none")
		List<String> resetTools,
		Instant createdOn,
		Instant updatedOn) {

	public static McpServerResponse from(McpServer server, long toolCount) {
		return from(server, toolCount, List.of());
	}

	public static McpServerResponse from(McpServer server, long toolCount, List<String> resetTools) {
		return new McpServerResponse(server.getId(), server.getName(), server.getSlug(), server.getBaseUrl(),
				server.getEndpointPath(), server.getTransport(), server.getProtocol(), server.getAuthHeaderName(),
				server.getAuthSecretEncrypted() != null, server.getStatus(), server.getLastCheckedAt(),
				server.getLastError(), server.isDiscoveryComplete(), toolCount, resetTools,
				server.getCreatedOn(), server.getUpdatedOn());
	}

}
