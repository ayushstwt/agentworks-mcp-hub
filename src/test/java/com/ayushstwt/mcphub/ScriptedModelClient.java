package com.ayushstwt.mcphub;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.ayushstwt.mcphub.run.ModelClient;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Plays prepared replies instead of asking a model. Each reply costs 10 and 5 tokens. */
class ScriptedModelClient implements ModelClient {

	private final Queue<Function<Prompt, ChatResponse>> script = new ConcurrentLinkedQueue<>();

	private final List<Prompt> prompts = new CopyOnWriteArrayList<>();

	private volatile Function<Prompt, ChatResponse> otherwise = prompt -> text("done");

	@Override
	public void checkAvailable(String model) {
	}

	@Override
	public ChatResponse call(Prompt prompt, Duration timeout) {
		prompts.add(prompt);
		Function<Prompt, ChatResponse> next = script.poll();
		return (next == null ? otherwise : next).apply(prompt);
	}

	/** Forgets the script and the prompts so far. */
	ScriptedModelClient reset() {
		script.clear();
		prompts.clear();
		otherwise = prompt -> text("done");
		return this;
	}

	ScriptedModelClient then(ChatResponse reply) {
		return then(prompt -> reply);
	}

	ScriptedModelClient then(Function<Prompt, ChatResponse> reply) {
		script.add(reply);
		return this;
	}

	void always(Function<Prompt, ChatResponse> reply) {
		otherwise = reply;
	}

	List<Prompt> prompts() {
		return prompts;
	}

	static ChatResponse text(String text) {
		return reply(new AssistantMessage(text));
	}

	static ChatResponse calls(String... namesAndArguments) {
		List<AssistantMessage.ToolCall> calls = new CopyOnWriteArrayList<>();
		for (int i = 0; i < namesAndArguments.length; i += 2) {
			calls.add(new AssistantMessage.ToolCall("call-" + i, "function", namesAndArguments[i],
					namesAndArguments[i + 1]));
		}
		return reply(AssistantMessage.builder().toolCalls(calls).build());
	}

	static ChatResponse reply(AssistantMessage message) {
		return new ChatResponse(List.of(new Generation(message)),
				ChatResponseMetadata.builder().usage(new DefaultUsage(10, 5)).build());
	}

	static List<String> offeredTools(Prompt prompt) {
		return ((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks()
			.stream()
			.map(tool -> tool.getToolDefinition().name())
			.toList();
	}

	/** What the tools answered last, by tool name. */
	static Map<String, String> lastResults(Prompt prompt) {
		Message last = prompt.getInstructions().getLast();
		return ((ToolResponseMessage) last).getResponses()
			.stream()
			.collect(Collectors.toMap(ToolResponseMessage.ToolResponse::name,
					ToolResponseMessage.ToolResponse::responseData));
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Config {

		@Bean
		@Primary
		ScriptedModelClient scriptedModelClient() {
			return new ScriptedModelClient();
		}

	}

}
