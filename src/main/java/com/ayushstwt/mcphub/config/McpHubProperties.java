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
		@Valid @DefaultValue Runs runs,
		@Valid @DefaultValue Approvals approvals,
		@Valid @DefaultValue Analytics analytics,
		@Valid @DefaultValue Retention retention) {

	/** Leaves out the keys. */
	@Override
	public String toString() {
		return "McpHubProperties[docs=" + docs + ", cors=" + cors + ", registry=" + registry + ", runs=" + runs
				+ ", approvals=" + approvals + ", analytics=" + analytics + ", retention=" + retention + "]";
	}

	public record Docs(@Name("public") @DefaultValue("false") boolean isPublic) {
	}

	public record Cors(@DefaultValue List<String> allowedOrigins) {
	}

	/**
	 * Limits of connections to MCP servers.
	 *
	 * @param readRetries how often one check may repeat requests that only read, after the connection
	 * failed; tool calls are never repeated
	 */
	public record Registry(
			@DefaultValue("false") boolean strict,
			@DefaultValue List<String> allowedHosts,
			@NotNull @DurationMin(millis = 1) @DefaultValue("5s") Duration connectTimeout,
			@NotNull @DurationMin(millis = 1) @DefaultValue("10s") Duration readTimeout,
			@NotNull @DurationMin(millis = 1) @DefaultValue("30s") Duration discoveryTimeout,
			@Min(0) @Max(3) @DefaultValue("1") int readRetries,
			@Min(1) @DefaultValue("20") int maxToolPages,
			@Min(1) @DefaultValue("500") int maxToolsPerServer,
			@NotNull @DefaultValue("2MB") DataSize maxResponseSize,
			@Min(1) @DefaultValue("4000") int maxDescriptionLength) {
	}

	/**
	 * Limits of agent runs. The upper bounds are fixed.
	 *
	 * @param maxSteps model calls per run; an agent can only lower it
	 * @param timeout time for a whole run, without the time it waits for approvals
	 * @param toolTimeout time for one tool call
	 * @param staleAfter time after which a run that is still RUNNING counts as interrupted
	 * @param sweepInterval how often such runs are looked for
	 */
	public record Runs(
			@Min(1) @Max(Runs.MAX_STEPS_CEILING) @DefaultValue("8") int maxSteps,
			@Min(1) @Max(200) @DefaultValue("50") int maxToolCalls,
			@NotNull @DurationMin(millis = 1) @DurationMax(minutes = 10) @DefaultValue("120s") Duration timeout,
			@Min(1) @Max(32) @DefaultValue("4") int maxConcurrent,
			@Min(1) @Max(100_000) @DefaultValue("8000") int maxToolResultChars,
			@Min(1) @Max(Runs.MAX_MESSAGE_CHARS_CEILING) @DefaultValue("8000") int maxMessageChars,
			@DefaultValue("true") boolean storeContent,
			@NotNull @DefaultValue("15m") Duration staleAfter,
			@NotNull @DurationMin(millis = 1) @DurationMax(minutes = 5) @DefaultValue("30s") Duration toolTimeout,
			@NotNull @DurationMin(millis = 100) @DefaultValue("1m") Duration sweepInterval) {

		public static final int MAX_STEPS_CEILING = 25;

		public static final int MAX_MESSAGE_CHARS_CEILING = 32_000;

		@AssertTrue(message = "must be longer than the run timeout")
		public boolean isStaleAfterLongerThanTimeout() {
			return staleAfter == null || timeout == null || staleAfter.compareTo(timeout) > 0;
		}

	}

	/**
	 * Limits of approvals. The upper bounds are fixed.
	 *
	 * @param expiry time to decide, and after that time to find a free slot for going on
	 * @param maxPending for all agents together
	 * @param maxArgumentsChars calls with longer arguments are denied without asking
	 * @param maxStateChars size of the saved conversation of a paused run
	 */
	public record Approvals(
			@NotNull @DurationMin(millis = 1) @DurationMax(hours = 24) @DefaultValue("30m") Duration expiry,
			@Min(1) @Max(10_000) @DefaultValue("100") int maxPending,
			@Min(1) @Max(10_000) @DefaultValue("20") int maxPendingPerAgent,
			@Min(1) @Max(32_000) @DefaultValue("4000") int maxArgumentsChars,
			@Min(1) @Max(10_000_000) @DefaultValue("2000000") int maxStateChars,
			@NotNull @DurationMin(millis = 100) @DefaultValue("1m") Duration sweepInterval) {
	}

	/**
	 * Limits of analytics. The upper bounds are fixed.
	 *
	 * @param maxRangeDays days in one request, including the first and the last
	 * @param queryTimeout time for one database query; a request can need a few
	 */
	public record Analytics(
			@Min(1) @Max(Analytics.MAX_RANGE_DAYS_CEILING) @DefaultValue("90") int maxRangeDays,
			@NotNull @DurationMin(millis = 1) @DurationMax(minutes = 5) @DefaultValue("10s") Duration queryTimeout) {

		public static final int MAX_RANGE_DAYS_CEILING = 366;

	}

	/**
	 * How long finished runs are kept. The upper bounds are fixed.
	 *
	 * @param runsDays days since a run finished; 0 keeps all runs
	 * @param batchSize runs deleted in one transaction
	 * @param maxTimePerSweep no new batch is started after that
	 */
	public record Retention(
			@DefaultValue("0") int runsDays,
			@Min(1) @Max(2000) @DefaultValue("200") int batchSize,
			@NotNull @DurationMin(seconds = 1) @DurationMax(hours = 24) @DefaultValue("1h") Duration sweepInterval,
			@NotNull @DurationMin(seconds = 1) @DurationMax(minutes = 10) @DefaultValue("30s")
			Duration maxTimePerSweep) {

		public static final int MIN_RUNS_DAYS = 7;

		public static final int MAX_RUNS_DAYS = 3650;

		public boolean enabled() {
			return runsDays > 0;
		}

		@AssertTrue(message = "runs-days must be 0, which keeps all runs, or from " + MIN_RUNS_DAYS + " to "
				+ MAX_RUNS_DAYS)
		public boolean isRunsDaysAllowed() {
			return runsDays == 0 || (runsDays >= MIN_RUNS_DAYS && runsDays <= MAX_RUNS_DAYS);
		}

	}

}
