package com.ayushstwt.mcphub.run;

import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;

/**
 * One tool call of a reply and what the hub thinks of it.
 *
 * @param key names the call towards Spring AI
 * @param callId names the call in the database, unique within its reply
 * @param binding null if the agent has no such tool
 * @param refusal a fixed text if the call must not be executed whatever a person says, otherwise null
 */
public record ReviewedCall(String key, String callId, ToolCall call, ApprovalBinding binding, boolean needsApproval,
		String refusal) {

	boolean waitsForApproval() {
		return needsApproval && refusal == null;
	}

	boolean refusedWithoutAsking() {
		return needsApproval && refusal != null;
	}

	Long toolId() {
		return binding == null ? null : binding.toolId();
	}

	/** Leaves out the arguments. */
	@Override
	public String toString() {
		return "ReviewedCall[callId=" + callId + "]";
	}

}
