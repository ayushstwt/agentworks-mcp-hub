package com.ayushstwt.mcphub.run;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.security.SecretCipher;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.part.MessagePart;
import org.springframework.ai.chat.messages.part.OpaquePayload;
import org.springframework.ai.chat.messages.part.TextPart;
import org.springframework.ai.chat.messages.part.ToolCallPart;
import org.springframework.ai.model.tool.ToolCallDecisions;
import org.springframework.stereotype.Component;

/**
 * Turns the state of a paused run into encrypted JSON and back. The JSON has its own format, because
 * Spring AI's messages cannot be read back. The model's reasoning is left out.
 */
@Component
@RequiredArgsConstructor
public class RunStateCodec {

	public static final int FORMAT = 1;

	private static final JsonMapper JSON = JsonMapper.shared();

	private final SecretCipher cipher;

	private final McpHubProperties properties;

	private record Saved(int format, Long runId, String model, int maxSteps, int stepSeq, List<SavedMessage> messages,
			List<SavedCall> calls) {
	}

	private record SavedMessage(MessageType type, String text, List<SavedToolCall> toolCalls,
			List<ToolResponse> toolResponses) {
	}

	/** @param payload what the provider wants to get back with the call, or null */
	private record SavedToolCall(ToolCall call, OpaquePayload payload) {
	}

	private record SavedCall(String callId, ApprovalBinding binding, boolean needsApproval, String refusal) {
	}

	/** Fails with E032 if the state is too large. */
	public String encode(RunState state) {
		String json = JSON.writeValueAsString(new Saved(FORMAT, state.runId(), state.model(), state.maxSteps(),
				state.stepSeq(), state.messages().stream().map(RunStateCodec::save).toList(),
				state.calls()
					.stream()
					.map(call -> new SavedCall(call.callId(), call.binding(), call.needsApproval(), call.refusal()))
					.toList()));
		if (json.length() > properties.approvals().maxStateChars()) {
			throw new ServiceException(ErrorMessages.E032);
		}
		return cipher.encrypt(json);
	}

	/** Fails with E032 if the state cannot be read or belongs to another run. */
	public RunState decode(Long runId, String encrypted) {
		try {
			Saved saved = JSON.readValue(cipher.decrypt(encrypted), Saved.class);
			if (saved.format() != FORMAT || !runId.equals(saved.runId())) {
				throw new ServiceException(ErrorMessages.E032);
			}
			List<Message> messages = saved.messages().stream().map(RunStateCodec::load).toList();
			return new RunState(runId, saved.model(), saved.maxSteps(), saved.stepSeq(), messages,
					calls(saved.calls(), (AssistantMessage) messages.getLast()));
		}
		catch (RuntimeException ex) {
			// The message can contain parts of the conversation.
			throw new ServiceException(ErrorMessages.E032);
		}
	}

	private static List<ReviewedCall> calls(List<SavedCall> saved, AssistantMessage reply) {
		List<String> keys = ToolCallDecisions.toolCallKeys(reply);
		List<ToolCall> toolCalls = reply.getToolCalls();
		if (saved.size() != toolCalls.size()) {
			throw new IllegalStateException("The calls do not belong to the reply");
		}
		List<ReviewedCall> calls = new ArrayList<>();
		for (int i = 0; i < saved.size(); i++) {
			SavedCall call = saved.get(i);
			calls.add(new ReviewedCall(keys.get(i), call.callId(), toolCalls.get(i), call.binding(),
					call.needsApproval(), call.refusal()));
		}
		return calls;
	}

	private static SavedMessage save(Message message) {
		return switch (message) {
			case AssistantMessage reply -> new SavedMessage(MessageType.ASSISTANT, reply.getText(),
					reply.getParts()
						.stream()
						.filter(ToolCallPart.class::isInstance)
						.map(ToolCallPart.class::cast)
						.map(part -> new SavedToolCall(part.toolCall(), part.payload()))
						.toList(),
					null);
			case ToolResponseMessage results ->
				new SavedMessage(MessageType.TOOL, null, null, results.getResponses());
			default -> new SavedMessage(message.getMessageType(), message.getText(), null, null);
		};
	}

	private static Message load(SavedMessage saved) {
		return switch (saved.type()) {
			case SYSTEM -> new SystemMessage(saved.text());
			case USER -> new UserMessage(saved.text());
			case TOOL -> ToolResponseMessage.builder().responses(saved.toolResponses()).build();
			case ASSISTANT -> {
				List<MessagePart> parts = new ArrayList<>();
				if (saved.text() != null && !saved.text().isEmpty()) {
					parts.add(TextPart.of(saved.text()));
				}
				saved.toolCalls().forEach(call -> parts.add(new ToolCallPart(call.call(), call.payload(), Map.of())));
				yield AssistantMessage.builder().parts(parts).build();
			}
		};
	}

}
