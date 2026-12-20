package com.ayushstwt.mcphub.registry;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * SHA-256 of everything that describes what a tool does: description, input schema and the
 * behaviour hints. A tool whose hash changes has to be classified again.
 */
public final class ToolDefinitionHash {

	private static final JsonMapper JSON = JsonMapper.builder()
		.enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
		.build();

	private ToolDefinitionHash() {
	}

	/** The order of the keys in the schema makes no difference. */
	public static String of(String description, Map<String, Object> inputSchema, ToolAnnotations annotations) {
		Map<String, Object> definition = new LinkedHashMap<>();
		definition.put("description", description);
		definition.put("inputSchema", inputSchema);
		if (annotations != null) {
			definition.put("readOnlyHint", annotations.readOnlyHint());
			definition.put("destructiveHint", annotations.destructiveHint());
			definition.put("idempotentHint", annotations.idempotentHint());
			definition.put("openWorldHint", annotations.openWorldHint());
		}
		// A missing hint is the same as a hint without a value.
		definition.values().removeIf(value -> value == null);
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(definition)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
