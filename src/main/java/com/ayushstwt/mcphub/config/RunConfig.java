package com.ayushstwt.mcphub.config;

import org.springframework.ai.model.tool.ToolCallConfirmationPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class RunConfig {

	/** Nothing needs approval yet, because only SAFE tools can be given to an agent. */
	@Bean
	ToolCallConfirmationPolicy toolCallConfirmationPolicy() {
		return ToolCallConfirmationPolicy.none();
	}

}
