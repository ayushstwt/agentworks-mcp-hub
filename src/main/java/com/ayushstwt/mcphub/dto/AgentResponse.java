package com.ayushstwt.mcphub.dto;

import java.time.Instant;
import java.util.List;

import com.ayushstwt.mcphub.entity.Agent;
import com.ayushstwt.mcphub.entity.McpTool;
import io.swagger.v3.oas.annotations.media.Schema;

public record AgentResponse(
		@Schema(example = "1") Long id,
		@Schema(example = "Calculator") String name,
		@Schema(example = "calculator") String slug,
		@Schema(nullable = true, example = "Answers arithmetic questions") String description,
		@Schema(example = "You solve arithmetic questions. Always use the tools to calculate.") String systemPrompt,
		@Schema(nullable = true, description = "Null for the configured default") String model,
		@Schema(nullable = true, example = "5", description = "Null for the configured limit") Integer maxSteps,
		@Schema(example = "true") boolean enabled,
		List<Tool> tools,
		Instant createdOn,
		Instant updatedOn) {

	/** Needs the servers of the tools to be loaded. */
	public static AgentResponse from(Agent agent, List<McpTool> tools) {
		return new AgentResponse(agent.getId(), agent.getName(), agent.getSlug(), agent.getDescription(),
				agent.getSystemPrompt(), agent.getModel(), agent.getMaxSteps(), agent.isEnabled(),
				tools.stream().map(Tool::from).toList(), agent.getCreatedOn(), agent.getUpdatedOn());
	}

	/** Leaves out the prompt. */
	@Override
	public String toString() {
		return "AgentResponse[id=" + id + "]";
	}

	@Schema(name = "AgentTool")
	public record Tool(
			@Schema(example = "10") Long id,
			@Schema(example = "calc.add") String qualifiedName,
			@Schema(example = "true", description = "False if the server stopped offering it; runs then go without it")
			boolean offered) {

		static Tool from(McpTool tool) {
			return new Tool(tool.getId(), tool.getQualifiedName(), tool.getRemovedAt() == null);
		}

	}

}
