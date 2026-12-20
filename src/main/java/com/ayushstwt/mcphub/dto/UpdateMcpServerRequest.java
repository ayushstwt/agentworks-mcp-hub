package com.ayushstwt.mcphub.dto;

import com.ayushstwt.mcphub.constants.McpProtocol;
import com.ayushstwt.mcphub.constants.McpTransportType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Replaces all settings. Without {@code authSecret} the stored one is kept, unless address or header
 * change. Without {@code authHeaderName} header and secret are removed.
 */
public record UpdateMcpServerRequest(
		@Schema(example = "Weather tools") @NotBlank @Size(max = 120) String name,
		@Schema(example = "weather", description = "Prefix of the qualified tool names") @NotBlank
		@Pattern(regexp = CreateMcpServerRequest.SLUG, message = CreateMcpServerRequest.SLUG_MESSAGE) String slug,
		@Schema(example = "https://mcp.example.com", description = "Scheme, host and optional port only")
		@NotBlank @Size(max = 2048) String baseUrl,
		@Schema(example = "/mcp", description = "Defaults to /mcp") @Size(max = 512) String endpointPath,
		@Schema(description = "Defaults to STREAMABLE_HTTP") McpTransportType transport,
		@Schema(example = "LEGACY", description = "Defaults to LEGACY. MODERN is not supported yet")
		McpProtocol protocol,
		@Schema(example = "Authorization", description = "Leave out to remove header and secret") @Size(max = 100)
		String authHeaderName,
		@Schema(example = "Bearer your-new-token", accessMode = Schema.AccessMode.WRITE_ONLY,
				description = "The full header value. Leave out to keep the stored one, which is only possible "
						+ "if baseUrl, endpointPath and authHeaderName stay the same")
		@Size(min = 8, max = 4096)
		@Pattern(regexp = CreateMcpServerRequest.SECRET, message = CreateMcpServerRequest.SECRET_MESSAGE)
		String authSecret) {

	/** Leaves out the secret. */
	@Override
	public String toString() {
		return "UpdateMcpServerRequest[slug=" + slug + "]";
	}

}
