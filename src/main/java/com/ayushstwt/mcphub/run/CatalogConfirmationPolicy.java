package com.ayushstwt.mcphub.run;

import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.model.tool.ToolCallConfirmationPolicy;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.stereotype.Component;

/**
 * Only calls of tools that the catalog has as SAFE run without approval. Anything that did not come
 * from the catalog needs one. Spring AI does not ask the policy again once it has decisions, so
 * {@link ApprovalGate} has to enforce it.
 */
@Component
public class CatalogConfirmationPolicy implements ToolCallConfirmationPolicy {

	@Override
	public boolean requiresConfirmation(ToolCall toolCall, ToolMetadata toolMetadata) {
		return !(toolMetadata instanceof CatalogToolMetadata catalog) || catalog.requiresConfirmation();
	}

}
