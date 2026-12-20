package com.ayushstwt.mcphub.registry;

import java.util.List;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Outcome of contacting a server.
 *
 * @param reachable whether the MCP handshake succeeded
 * @param problem what went wrong, or null if all tools were read
 * @param tools the tools that were read, possibly not all of them
 */
public record DiscoveryResult(boolean reachable, Problem problem, List<DiscoveredTool> tools) {

	/** Only a complete result says anything about tools that are missing from it. */
	public boolean complete() {
		return reachable && problem == null;
	}

	public static DiscoveryResult unreachable(Problem problem) {
		return new DiscoveryResult(false, problem, List.of());
	}

	/** The texts are fixed, so nothing a server sends can end up in the stored error. */
	@Getter
	@RequiredArgsConstructor
	public enum Problem {

		CONNECTION_FAILED("Could not connect to the server"),
		TIMED_OUT("The server did not answer in time"),
		ADDRESS_NOT_ALLOWED("The server address is not allowed"),
		CREDENTIALS_REJECTED("The server rejected the credentials"),
		SECRET_UNREADABLE("The stored secret could not be decrypted, please set it again"),
		INVALID_RESPONSE("The server did not give a valid MCP response"),
		TOO_MANY_PAGES("The server has more tool pages than allowed"),
		TOO_MANY_TOOLS("The server has more tools than allowed"),
		TOOLS_SKIPPED("Some tools were skipped because their name is not usable");

		private final String message;

	}

}
