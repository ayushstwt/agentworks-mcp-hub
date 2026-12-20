package com.ayushstwt.mcphub.run;

import java.time.Duration;

import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

/** Asks the model once. Never runs tools itself. */
public interface ModelClient {

	/**
	 * Fails with E022 if no call could succeed because of missing configuration.
	 *
	 * @param model the model of the agent, or null for the default
	 */
	void checkAvailable(String model);

	/**
	 * Failures have one of the codes E022 to E024 and no further details.
	 *
	 * @param prompt has {@code ToolCallingChatOptions}, whose model may be null for the default
	 */
	ChatResponse call(Prompt prompt, Duration timeout);

}
