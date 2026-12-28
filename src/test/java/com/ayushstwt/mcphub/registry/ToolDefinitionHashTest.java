package com.ayushstwt.mcphub.registry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolDefinitionHashTest {

	private static final String HASH = ToolDefinitionHash.of("Adds", Map.of("type", "object"), null);

	@Test
	void theOrderOfKeysMakesNoDifference() {
		Map<String, Object> first = new LinkedHashMap<>();
		first.put("type", "object");
		first.put("properties", Map.of());
		Map<String, Object> second = new LinkedHashMap<>();
		second.put("properties", Map.of());
		second.put("type", "object");

		assertThat(ToolDefinitionHash.of("Adds", first, null)).isEqualTo(ToolDefinitionHash.of("Adds", second, null))
			.matches("[0-9a-f]{64}");
	}

	@Test
	void everyPartOfTheDefinitionCounts() {
		assertThat(ToolDefinitionHash.of("Adds.", Map.of("type", "object"), null)).isNotEqualTo(HASH);
		assertThat(ToolDefinitionHash.of("Adds", Map.of("type", "string"), null)).isNotEqualTo(HASH);
		assertThat(hashWith(true, null, null, null)).isNotEqualTo(HASH).isNotEqualTo(hashWith(false, null, null, null));
		assertThat(hashWith(null, true, null, null)).isNotEqualTo(HASH);
		assertThat(hashWith(null, null, true, null)).isNotEqualTo(HASH);
		assertThat(hashWith(null, null, null, true)).isNotEqualTo(HASH);
		assertThat(hashWith(null, null, null, null)).isEqualTo(HASH);
	}

	/**
	 * Calculated without the class. If this fails, every tool of every installation would go back to
	 * UNCLASSIFIED after an upgrade.
	 */
	@Test
	void theHashOfADefinitionNeverChanges() {
		assertThat(ToolDefinitionHash.of("Sends an email",
				Map.of("type", "object", "properties", Map.of("to", Map.of("type", "string")), "required",
						List.of("to")),
				new ToolAnnotations("any title", false, false, null, true, null)))
			.isEqualTo("9a0dd237b0ca7d134f24d4bc136b243cd136dd4ee733c696514b20003807cbc4");
	}

	private static String hashWith(Boolean readOnly, Boolean destructive, Boolean idempotent, Boolean openWorld) {
		return ToolDefinitionHash.of("Adds", Map.of("type", "object"),
				new ToolAnnotations("any title", readOnly, destructive, idempotent, openWorld, null));
	}

}
