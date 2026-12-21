package com.ayushstwt.mcphub.run;

import java.util.Map;

import com.ayushstwt.mcphub.entity.McpTool;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.registry.McpSession;
import com.ayushstwt.mcphub.registry.McpSession.ToolResult;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.ai.util.json.schema.JsonSchemaUtils;

/**
 * Offers one tool of an MCP server to the model, described as it was classified. Spring AI's own
 * class is not used, because it logs the texts of failed calls.
 */
@Slf4j
class McpToolCallback implements ToolCallback {

	static final String FAILED = "The tool call failed";

	static final String INVALID_ARGUMENTS = "The tool call failed: the arguments are not a JSON object";

	private static final TypeReference<Map<String, Object>> OBJECT = new TypeReference<>() {
	};

	@Getter
	private final ToolDefinition toolDefinition;

	private final McpTool tool;

	private final McpSession session;

	private final RunTrace trace;

	private final Redactor redactor;

	private final ApprovalGate gate;

	private final int maxResultChars;

	McpToolCallback(McpTool tool, McpSession session, RunTrace trace, Redactor redactor, ApprovalGate gate,
			int maxResultChars) {
		this.tool = tool;
		this.session = session;
		this.trace = trace;
		this.redactor = redactor;
		this.gate = gate;
		this.maxResultChars = maxResultChars;
		String description = tool.getDescription();
		this.toolDefinition = ToolDefinition.builder()
			.name(tool.getQualifiedName())
			.description(description == null || description.isBlank() ? tool.getName() : description)
			.inputSchema(JsonSchemaUtils
				.ensureValidInputSchema(JsonMapper.shared().writeValueAsString(tool.getInputSchema())))
			.build();
	}

	/** As it was when the run was started or resumed. */
	McpTool tool() {
		return tool;
	}

	@Override
	public ToolMetadata getToolMetadata() {
		return new CatalogToolMetadata(tool.getRiskLevel());
	}

	/**
	 * Refuses calls that the gate has no permit for. Only throws if the run has ended or its agent
	 * was disabled. The model gets a fixed text for every failure.
	 */
	@Override
	public String call(String input) {
		trace.checkRunning();
		String refusal;
		try {
			refusal = gate.redeem(tool.getId(), input);
		}
		catch (ServiceException ex) {
			trace.denied(tool.getId(), toolDefinition.name(), input, ex.getErrorMessage().getMessage());
			throw ex;
		}
		if (refusal != null) {
			trace.denied(tool.getId(), toolDefinition.name(), input, refusal);
			return refusal;
		}
		trace.beginToolCall(tool.getId(), toolDefinition.name(), input);
		Map<String, Object> arguments;
		try {
			arguments = input == null || input.isBlank() ? Map.of() : JsonMapper.shared().readValue(input, OBJECT);
		}
		catch (JacksonException ex) {
			return fail(INVALID_ARGUMENTS);
		}
		ToolResult result;
		try {
			result = session.callTool(tool.getName(), arguments == null ? Map.of() : arguments);
		}
		catch (RuntimeException ex) {
			log.warn("Call of tool {} failed: {}", tool.getId(), ex.getClass().getSimpleName());
			return fail(FAILED);
		}
		if (result.error()) {
			log.warn("Tool {} reported an error", tool.getId());
			return fail(FAILED);
		}
		String text = redactor.redact(result.text(), maxResultChars);
		trace.succeeded(text);
		return text;
	}

	private String fail(String note) {
		trace.failed(note);
		return note;
	}

}
