package com.ayushstwt.mcphub.config;

import java.time.Duration;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.Name;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/** The keys are checked by {@link StartupKeyCheck}, not by constraints, because binding errors print the value. */
@Validated
@ConfigurationProperties("mcphub")
public record McpHubProperties(
		String adminApiKey,
		String secretKey,
		@DefaultValue Docs docs,
		@DefaultValue Cors cors,
		@Valid @DefaultValue Registry registry,
		@Valid @DefaultValue Runs runs) {

	/** Leaves out the keys. */
	@Override
	public String toString() {
		return "McpHubProperties[docs=" + docs + ", cors=" + cors + ", registry=" + registry + ", runs=" + runs + "]";
	}

	public record Docs(@Name("public") @DefaultValue("false") boolean isPublic) {
	}

	public record Cors(@DefaultValue List<String> allowedOrigins) {
	}

	public record Registry(
			@DefaultValue("false") boolean strict,
			@DefaultValue List<String> allowedHosts,
			@NotNull @DurationMin(millis = 1) @DefaultValue("5s") Duration connectTimeout,
			@NotNull @DurationMin(millis = 1) @DefaultValue("10s") Duration readTimeout,
			@NotNull @DurationMin(millis = 1) @DefaultValue("30s") Duration discoveryTimeout,
			@Min(1) @DefaultValue("20") int maxToolPages,
			@Min(1) @DefaultValue("500") int maxToolsPerServer,
			@NotNull @DefaultValue("2MB") DataSize maxResponseSize,
			@Min(1) @DefaultValue("4000") int maxDescriptionLength) {
	}

	/**
	 * Limits of agent runs. The upper bounds are fixed.
	 *
	 * @param maxSteps model calls per run; an agent can only lower it
	 * @param staleAfter age after which a run that is still RUNNING at startup counts as interrupted
	 */
	public record Runs(
			@Min(1) @Max(25) @DefaultValue("8") int maxSteps,
			@Min(1) @Max(200) @DefaultValue("50") int maxToolCalls,
			@NotNull @DurationMin(millis = 1) @DurationMax(minutes = 10) @DefaultValue("120s") Duration timeout,
			@Min(1) @Max(32) @DefaultValue("4") int maxConcurrent,
			@Min(1) @Max(100_000) @DefaultValue("8000") int maxToolResultChars,
			@Min(1) @Max(32_000) @DefaultValue("8000") int maxMessageChars,
			@DefaultValue("true") boolean storeContent,
			@NotNull @DefaultValue("15m") Duration staleAfter) {

		@AssertTrue(message = "must be longer than the run timeout")
		public boolean isStaleAfterLongerThanTimeout() {
			return staleAfter == null || timeout == null || staleAfter.compareTo(timeout) > 0;
		}

	}

}
