package com.ayushstwt.mcphub.config;

import java.time.Duration;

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
			"stale-after=120s", "tool-timeout=0s", "tool-timeout=6m", "sweep-interval=0s" })
	void rejectsValuesOutsideTheBounds(String property) {
		context.withPropertyValues("mcphub.runs." + property).run(started -> assertThat(started).hasFailed());
	}

	@Test
	void theDefaultsOfApprovalsAreValid() {
		context.run(started -> assertThat(started.getBean(McpHubProperties.class).approvals())
			.returns(Duration.ofMinutes(30), McpHubProperties.Approvals::expiry)
			.returns(4000, McpHubProperties.Approvals::maxArgumentsChars));
	}

	@ParameterizedTest
	@ValueSource(strings = { "expiry=0s", "expiry=25h", "max-pending=0", "max-pending-per-agent=0",
			"max-arguments-chars=32001", "max-state-chars=0", "sweep-interval=0s" })
	void rejectsApprovalValuesOutsideTheBounds(String property) {
		context.withPropertyValues("mcphub.approvals." + property).run(started -> assertThat(started).hasFailed());
	}

	@Test
	void theDefaultsOfAnalyticsAreValid() {
		context.run(started -> assertThat(started.getBean(McpHubProperties.class).analytics())
			.returns(90, McpHubProperties.Analytics::maxRangeDays)
			.returns(Duration.ofSeconds(10), McpHubProperties.Analytics::queryTimeout));
	}

	@ParameterizedTest
	@ValueSource(strings = { "max-range-days=0", "max-range-days=367", "query-timeout=0s", "query-timeout=6m" })
	void rejectsAnalyticsValuesOutsideTheBounds(String property) {
		context.withPropertyValues("mcphub.analytics." + property).run(started -> assertThat(started).hasFailed());
	}

	@Test
	void oneReadRetryIsTheDefault() {
		context.run(started -> assertThat(started.getBean(McpHubProperties.class).registry().readRetries())
			.isEqualTo(1));
	}

	@ParameterizedTest
	@ValueSource(strings = { "-1", "4" })
	void rejectsReadRetriesOutsideTheBounds(String retries) {
		context.withPropertyValues("mcphub.registry.read-retries=" + retries)
			.run(started -> assertThat(started).hasFailed());
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(McpHubProperties.class)
	static class Properties {
	}

}
