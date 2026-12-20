package com.ayushstwt.mcphub.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class RunLimitsTest {

	private final ApplicationContextRunner context = new ApplicationContextRunner()
		.withUserConfiguration(Properties.class);

	@Test
	void theDefaultsAreValid() {
		context.run(started -> assertThat(started.getBean(McpHubProperties.class).runs())
			.returns(8, McpHubProperties.Runs::maxSteps)
			.returns(50, McpHubProperties.Runs::maxToolCalls)
			.returns(true, McpHubProperties.Runs::storeContent));
	}

	@ParameterizedTest
	@ValueSource(strings = { "max-steps=0", "max-steps=26", "max-tool-calls=201", "timeout=11m", "timeout=0s",
			"max-concurrent=33", "max-concurrent=0", "max-tool-result-chars=100001", "max-message-chars=32001",
			"stale-after=120s" })
	void rejectsValuesOutsideTheBounds(String property) {
		context.withPropertyValues("mcphub.runs." + property).run(started -> assertThat(started).hasFailed());
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(McpHubProperties.class)
	static class Properties {
	}

}
