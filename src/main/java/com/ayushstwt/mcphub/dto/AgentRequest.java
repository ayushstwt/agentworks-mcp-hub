package com.ayushstwt.mcphub.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Creates an agent or replaces its settings. The tools are set separately. */
public record AgentRequest(
		@Schema(example = "Calculator") @NotBlank @Size(max = 120) String name,
		@Schema(example = "calculator") @NotBlank
		@Pattern(regexp = CreateMcpServerRequest.SLUG, message = CreateMcpServerRequest.SLUG_MESSAGE) String slug,
		@Schema(example = "Answers arithmetic questions") @Size(max = 1000) String description,
		@Schema(example = "You solve arithmetic questions. Always use the tools to calculate.")
		@NotBlank @Size(max = 8000) String systemPrompt,
		@Schema(description = "Model name at the provider. Leave out for the configured default")
		@Size(max = 200) String model,
		@Schema(example = "5", description = "Model calls per run. Leave out for the configured limit, which is also "
				+ "the highest value")
		@Min(1) Integer maxSteps,
		@Schema(example = "true", description = "Defaults to true for a new agent and stays as it is in an update")
		Boolean enabled) {

	/** Leaves out the prompt. */
	@Override
	public String toString() {
		return "AgentRequest[slug=" + slug + "]";
	}

}
