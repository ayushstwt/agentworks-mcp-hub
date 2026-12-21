package com.ayushstwt.mcphub.run;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import com.ayushstwt.mcphub.entity.McpServer;
import com.ayushstwt.mcphub.entity.McpTool;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a decision about a tool call is tied to. If any of this is different when the call is about
 * to be executed, the decision does not count.
 *
 * @param definitionHash can be null for a tool that has not been refreshed for long
 * @param destinationHash of the address the call goes to and the header its credential is sent in
 */
public record ApprovalBinding(Long toolId, String definitionHash, String destinationHash, String argumentsHash) {

	/** @param tool needs its server to be loaded */
	public static ApprovalBinding of(McpTool tool, String arguments) {
		return new ApprovalBinding(tool.getId(), tool.getDefinitionHash(), destinationHash(tool.getServer()),
				argumentsHash(arguments));
	}

	public static String destinationHash(McpServer server) {
		return sha256(JsonMapper.shared()
			.writeValueAsString(List.of(server.getBaseUrl(), server.getEndpointPath(),
					Objects.toString(server.getAuthHeaderName(), ""))));
	}

	/** Of the exact text. No arguments are the same as an empty object, as for the tool calling manager. */
	public static String argumentsHash(String arguments) {
		return sha256(arguments == null || arguments.isBlank() ? "{}" : arguments);
	}

	/** Whether the tool is still defined the same way and still leads to the same place. */
	public boolean fits(McpTool current) {
		return toolId.equals(current.getId()) && definitionHash != null
				&& definitionHash.equals(current.getDefinitionHash())
				&& destinationHash.equals(destinationHash(current.getServer()));
	}

	private static String sha256(String text) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
