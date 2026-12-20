package com.ayushstwt.mcphub.entity;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class BaseEntitySerializationTest {

	@Test
	void flagsAreNotSerializedAndTimestampsAreIso8601() {
		McpServer server = new McpServer();
		server.onCreate();

		JsonNode json = JsonMapper.shared().valueToTree(server);

		assertThat(json.propertyNames()).contains("id", "createdOn", "updatedOn")
			.doesNotContain("active", "deleted", "new", "isActive", "isDeleted");
		assertThat(json.get("createdOn").asString()).matches("\\d{4}-\\d\\d-\\d\\dT.*Z");
	}

	@Test
	void creatingKeepsTheFlags() {
		McpServer server = new McpServer();
		server.setActive(false);

		server.onCreate();

		assertThat(server.isActive()).isFalse();
		assertThat(server.isDeleted()).isFalse();
	}

	@Test
	void equalityIsBasedOnTypeAndId() {
		McpServer first = new McpServer();
		McpServer second = new McpServer();
		Set<McpServer> set = new HashSet<>(Set.of(first));
		assertThat(first).isNotEqualTo(second);

		first.setId(1L);
		second.setId(1L);
		McpTool tool = new McpTool();
		tool.setId(1L);

		assertThat(first).isEqualTo(second).isNotEqualTo(tool);
		assertThat(set).contains(first);
	}

}
