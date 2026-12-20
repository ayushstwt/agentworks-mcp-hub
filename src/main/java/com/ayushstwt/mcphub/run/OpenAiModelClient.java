package com.ayushstwt.mcphub.run;

import java.time.Duration;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIRetryableException;
import com.openai.errors.OpenAIServiceException;
import lombok.extern.slf4j.Slf4j;

import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Uses an OpenAI-compatible provider, by default Groq. */
@Slf4j
@Component
public class OpenAiModelClient implements ModelClient {

	private final OpenAiChatModel chatModel;

	private final boolean keySet;

	private final String defaultModel;

	public OpenAiModelClient(OpenAiChatModel chatModel, @Value("${spring.ai.openai.api-key:}") String apiKey,
			@Value("${spring.ai.openai.chat.model:}") String defaultModel) {
		this.chatModel = chatModel;
		this.keySet = !apiKey.isBlank();
		this.defaultModel = defaultModel;
	}

	/** Without a key the client would still send the prompt, so this has to be checked first. */
	@Override
	public void checkAvailable(String model) {
		if (!keySet || modelOrDefault(model).isBlank()) {
			log.warn("Model provider not configured: {}", keySet ? "no model set" : "no API key set");
			throw new ServiceException(ErrorMessages.E022);
		}
	}

	@Override
	public ChatResponse call(Prompt prompt, Duration timeout) {
		ToolCallingChatOptions requested = (ToolCallingChatOptions) prompt.getOptions();
		checkAvailable(requested.getModel());
		// Options of a prompt replace the configured ones, so they have to start from those.
		OpenAiChatOptions options = chatModel.getOptions()
			.mutate()
			.model(modelOrDefault(requested.getModel()))
			.toolCallbacks(requested.getToolCallbacks())
			.timeout(timeout)
			.build();
		try {
			return chatModel.call(new Prompt(prompt.getInstructions(), options));
		}
		catch (RuntimeException ex) {
			ErrorMessages error = errorOf(ex);
			// The message can contain the provider's answer, so it is neither logged nor kept as a cause.
			log.warn("Model call failed: {} ({})", error.name(), ex.getClass().getSimpleName());
			throw new ServiceException(error);
		}
	}

	private String modelOrDefault(String model) {
		return model == null ? defaultModel : model;
	}

	private static ErrorMessages errorOf(RuntimeException ex) {
		if (ex instanceof OpenAIServiceException answer) {
			int status = answer.statusCode();
			if (status == 429) {
				return ErrorMessages.E023;
			}
			return status == 401 || status == 403 || status >= 500 ? ErrorMessages.E022 : ErrorMessages.E024;
		}
		return ex instanceof OpenAIIoException || ex instanceof OpenAIRetryableException ? ErrorMessages.E022
				: ErrorMessages.E024;
	}

}
