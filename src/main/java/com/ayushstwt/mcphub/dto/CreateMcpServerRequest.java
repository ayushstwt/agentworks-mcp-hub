package com.ayushstwt.mcphub.dto;

import com.ayushstwt.mcphub.constants.McpProtocol;
import com.ayushstwt.mcphub.constants.McpTransportType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The secret is stored encrypted and never returned. */
public record CreateMcpServerRequest(
		@Schema(example = "Weather tools") @NotBlank @Size(max = 120) String name,
		@Schema(example = "weather", description = "Prefix of the qualified tool names") @NotBlank
		@Pattern(regexp = SLUG, message = SLUG_MESSAGE) String slug,
		@Schema(example = "https://mcp.example.com", description = "Scheme, host and optional port only")
		@NotBlank @Size(max = 2048) String baseUrl,
		@Schema(example = "/mcp", description = "Defaults to /mcp") @Size(max = 512) String endpointPath,
		@Schema(description = "Defaults to STREAMABLE_HTTP") McpTransportType transport,
		@Schema(example = "LEGACY", description = "Defaults to LEGACY. MODERN is not supported yet")
		McpProtocol protocol,
		@Schema(example = "Authorization") @Size(max = 100) String authHeaderName,
		@Schema(example = "Bearer your-token", accessMode = Schema.AccessMode.WRITE_ONLY,
				description = "The full header value")
		@Size(min = 8, max = 4096) @Pattern(regexp = SECRET, message = SECRET_MESSAGE) String authSecret) {

	static final String SLUG = "[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?";

	static final String SLUG_MESSAGE = "must be 1 to 63 lowercase letters, digits or inner hyphens";

	static final String SECRET = "[!-~]([ -~]*[!-~])?";

	static final String SECRET_MESSAGE = "must be printable ASCII without surrounding spaces";

	/** Leaves out the secret. */
	@Override
	public String toString() {
		return "CreateMcpServerRequest[slug=" + slug + "]";
	}

}
