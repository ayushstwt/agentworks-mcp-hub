package com.ayushstwt.mcphub.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AgentToolsRequest(
		@Schema(example = "[10, 11]", description = "All tools the agent may use. An empty list removes all")
		@NotNull @Size(max = 128) List<@NotNull Long> toolIds) {
}
