package com.ayushstwt.mcphub;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import com.ayushstwt.mcphub.entity.McpServer;
import com.ayushstwt.mcphub.registry.DiscoveredTool;
import com.ayushstwt.mcphub.registry.DiscoveryResult;
import com.ayushstwt.mcphub.registry.DiscoveryResult.Problem;
import com.ayushstwt.mcphub.registry.McpServerConnector;
import com.ayushstwt.mcphub.registry.McpSession;
import com.ayushstwt.mcphub.registry.ToolDefinitionHash;

/** Gives a prepared result instead of connecting. */
class FakeMcpServerConnector implements McpServerConnector {

	private DiscoveryResult result = complete();

	private Runnable whileConnected = () -> {
	};

	@Override
	public DiscoveryResult discover(McpServer server) {
		whileConnected.run();
		return result;
	}

	@Override
	public McpSession open(McpServer server) {
		throw new UnsupportedOperationException();
	}

	void respondWith(DiscoveryResult result) {
		this.result = result;
		this.whileConnected = () -> {
		};
	}

	/** Runs something between the start of the check and the saving of its result. */
	void whileConnected(Runnable action) {
		this.whileConnected = action;
	}

	static DiscoveryResult complete(DiscoveredTool... tools) {
		return new DiscoveryResult(true, null, List.of(tools));
	}

	static DiscoveryResult incomplete(Problem problem, DiscoveredTool... tools) {
		return new DiscoveryResult(true, problem, Arrays.asList(tools));
	}

	static DiscoveredTool tool(String name, String description) {
		Map<String, Object> schema = Map.of("type", "object", "required", List.of("a"));
		return new DiscoveredTool(name, null, description, false, schema,
				ToolDefinitionHash.of(description, schema, null));
	}

}
