package com.ayushstwt.mcphub.run;

import java.util.List;
import java.util.Map;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.security.AesGcmSecretCipher;
import org.junit.jupiter.api.Test;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.part.OpaquePayload;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.messages.part.ToolCallPart;
import org.springframework.ai.model.tool.ToolCallDecisions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class RunStateCodecTest {

	private static final String ODD = "{ \"to\":\"a\",  \"n\":1.0, \"s\":\"\u00e9\ud83d\ude00\\u200b\" }";

	private final RunStateCodec codec = codec("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", 100_000);

	@Test
	void theStateSurvivesWithAllCallIdsAndTheExactArguments() {
		AssistantMessage reply = AssistantMessage.builder()
			.part(ReasoningPart.of("secret thoughts"))
			.part(new ToolCallPart(new ToolCall("call_a", "function", "m.add", "{}"), new OpaquePayload("p", "k", "{}"),
					Map.of()))
			.part(ToolCallPart.of(new ToolCall("same", "function", "m.mail", ODD)))
			.part(ToolCallPart.of(new ToolCall("same", "function", "m.mail", ODD)))
			.part(ToolCallPart.of(new ToolCall("", "function", "m.mail", "")))
			.build();
		ToolResponseMessage results = ToolResponseMessage.builder()
			.responses(List.of(new ToolResponse("call_1", "m.add", "5")))
			.build();
		List<String> keys = ToolCallDecisions.toolCallKeys(reply);
		ApprovalBinding binding = new ApprovalBinding(1L, "d", "s", "a");
		List<ReviewedCall> calls = List.of(call(keys.get(0), reply, 0, binding, false, null),
				call(keys.get(1), reply, 1, binding, true, null), call(keys.get(2), reply, 2, binding, true, "too long"),
				call(keys.get(3), reply, 3, null, false, "unknown"));
		List<Message> messages = List.of(new SystemMessage("system"), new UserMessage("user"),
				AssistantMessage.builder()
					.content("text")
					.toolCalls(List.of(new ToolCall("call_1", "function", "m.add", "{}")))
					.build(),
				results, reply);

		String encrypted = codec.encode(new RunState(7L, "model", 5, 9, messages, calls));
		RunState state = codec.decode(7L, encrypted);

		assertThat(encrypted).startsWith("v1:").doesNotContain("system", "mail", "same");
		assertThat(state.model()).isEqualTo("model");
		assertThat(state.maxSteps()).isEqualTo(5);
		assertThat(state.stepSeq()).isEqualTo(9);
		assertThat(state.calls()).isEqualTo(calls);
		assertThat(state.messages().subList(0, 4)).isEqualTo(messages.subList(0, 4));
		AssistantMessage restored = (AssistantMessage) state.messages().getLast();
		assertThat(restored.getToolCalls()).isEqualTo(reply.getToolCalls());
		assertThat(ToolCallDecisions.toolCallKeys(restored)).isEqualTo(keys).containsExactly("call_a", "#1", "#2", "#3");
		assertThat(((ToolCallPart) restored.getParts().getFirst()).payload()).isEqualTo(new OpaquePayload("p", "k", "{}"));
		assertThat(restored.getReasoning()).isEmpty();
	}

	@Test
	void aStateOnlyFitsItsOwnRunAndKey() {
		String encrypted = codec.encode(new RunState(7L, null, 5, 1, List.of(new UserMessage("x"),
				new AssistantMessage("y")), List.of()));

		assertUnreadable(codec, 8L, encrypted);
		assertUnreadable(codec, 7L, encrypted.substring(0, encrypted.length() - 8) + "AAAAAAA=");
		assertUnreadable(codec("YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODk=", 100_000), 7L, encrypted);
	}

	@Test
	void aStateThatIsTooLargeIsRefused() {
		RunState state = new RunState(7L, null, 5, 1, List.of(new UserMessage("x".repeat(500))), List.of());

		assertThatExceptionOfType(ServiceException.class)
			.isThrownBy(() -> codec("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", 500).encode(state))
			.returns(ErrorMessages.E032, ServiceException::getErrorMessage);
	}

	private static void assertUnreadable(RunStateCodec codec, Long runId, String encrypted) {
		assertThatExceptionOfType(ServiceException.class).isThrownBy(() -> codec.decode(runId, encrypted))
			.withNoCause()
			.returns(ErrorMessages.E032, ServiceException::getErrorMessage);
	}

	private static ReviewedCall call(String key, AssistantMessage reply, int index, ApprovalBinding binding,
			boolean needsApproval, String refusal) {
		return new ReviewedCall(key, key, reply.getToolCalls().get(index), binding, needsApproval, refusal);
	}

	private static RunStateCodec codec(String key, int maxStateChars) {
		McpHubProperties properties = new McpHubProperties("", key, null, null, null, null,
				new McpHubProperties.Approvals(null, 1, 1, 1, maxStateChars, null), null, null);
		return new RunStateCodec(new AesGcmSecretCipher(properties), properties);
	}

}
