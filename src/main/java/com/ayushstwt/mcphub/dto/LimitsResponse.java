package com.ayushstwt.mcphub.dto;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.config.McpHubProperties.Analytics;
import com.ayushstwt.mcphub.config.McpHubProperties.Runs;
import io.swagger.v3.oas.annotations.media.Schema;

/** Limits that depend on the configuration, for checking a form before it is sent. Only plain numbers. */
public record LimitsResponse(
		@Schema(description = "Characters of the message to an agent") Limit runMessageChars,
		@Schema(description = "Model calls per run. The configured value is also the default, and the highest value "
				+ "that an agent can have")
		Limit runSteps,
		@Schema(description = "Days in one range of the run list and the analytics, including the first and the last")
		Limit dateRangeDays) {

	public static LimitsResponse from(McpHubProperties properties) {
		return new LimitsResponse(new Limit(properties.runs().maxMessageChars(), Runs.MAX_MESSAGE_CHARS_CEILING),
				new Limit(properties.runs().maxSteps(), Runs.MAX_STEPS_CEILING),
				new Limit(properties.analytics().maxRangeDays(), Analytics.MAX_RANGE_DAYS_CEILING));
	}

	/**
	 * @param configured what this hub accepts
	 * @param ceiling the highest value that any hub can be configured with
	 */
	@Schema(name = "Limit")
	public record Limit(
			@Schema(example = "8000", description = "The highest value that this hub accepts") int configured,
			@Schema(example = "32000", description = "The highest value that any hub can be configured with")
			int ceiling) {
	}

}
