package com.ayushstwt.mcphub.registry;

import java.util.Map;

/** An open connection to one server. */
public interface McpSession extends AutoCloseable {

	/**
	 * Reads the tools as the server offers them now.
	 *
	 * @throws McpConnectionException if that fails
	 */
	DiscoveryResult readTools();

	/** Failures are thrown as they come, so their messages must not be logged, stored or passed on. */
	ToolResult callTool(String name, Map<String, Object> arguments);

	@Override
	void close();

	/**
	 * Untrusted text from the server.
	 *
	 * @param error whether the server reported that the tool failed
	 */
	record ToolResult(boolean error, String text) {
	}

}
