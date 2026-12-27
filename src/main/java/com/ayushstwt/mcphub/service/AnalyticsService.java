package com.ayushstwt.mcphub.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.constants.RunStatus;
import com.ayushstwt.mcphub.dto.AgentAnalyticsResponse;
import com.ayushstwt.mcphub.dto.AnalyticsSummaryResponse;
import com.ayushstwt.mcphub.dto.DailyAnalyticsResponse;
import com.ayushstwt.mcphub.dto.ToolAnalyticsResponse;
import com.ayushstwt.mcphub.exception.AppException;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.repository.AnalyticsRepository;
import com.ayushstwt.mcphub.repository.AnalyticsRepository.RunTotals;
import com.ayushstwt.mcphub.repository.AnalyticsRepository.StepTotals;

import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Reads numbers about runs. All dates are UTC days, and both ends of a range are included. */
@Service
public class AnalyticsService {

	private static final int DEFAULT_DAYS = 7;

	private static final int MIN_YEAR = 1970;

	private static final int MAX_YEAR = 9999;

	private final AnalyticsRepository analytics;

	private final McpHubProperties.Analytics limits;

	private final TransactionTemplate transaction;

	public AnalyticsService(AnalyticsRepository analytics, McpHubProperties properties,
			PlatformTransactionManager transactionManager) {
		this.analytics = analytics;
		this.limits = properties.analytics();
		this.transaction = new TransactionTemplate(transactionManager);
		this.transaction.setReadOnly(true);
		// All queries of one response see the same data, so its numbers fit together.
		this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
	}

	/** @param from null, together with {@code to}, for the last days until today */
	public AnalyticsSummaryResponse summary(LocalDate from, LocalDate to) {
		return read(from, to, (first, last) -> {
			RunTotals runs = analytics.runTotals(first, last);
			StepTotals steps = analytics.stepTotals(first, last);
			return new AnalyticsSummaryResponse(first, last, runs.runs(), byStatus(runs), runs.successRate(),
					runs.measured(), runs.averageDurationMs(), runs.p95DurationMs(), runs.promptTokens(),
					runs.completionTokens(), averageSteps(runs, steps), steps.toolCalls(), steps.toolErrors(),
					steps.toolDenied(), analytics.approvalTotals(first, last), analytics.countAwaitingApproval(),
					analytics.oldestRunStart().orElse(null));
		});
	}

	public List<DailyAnalyticsResponse> daily(LocalDate from, LocalDate to) {
		return read(from, to, analytics::daily);
	}

	public List<ToolAnalyticsResponse> tools(LocalDate from, LocalDate to, int limit) {
		return read(from, to, (first, last) -> analytics.tools(first, last, limit));
	}

	public List<AgentAnalyticsResponse> agents(LocalDate from, LocalDate to, int limit) {
		return read(from, to, (first, last) -> analytics.agents(first, last, limit));
	}

	private <T> T read(LocalDate from, LocalDate to, BiFunction<LocalDate, LocalDate, T> query) {
		LocalDate last = from == null && to == null ? LocalDate.now(ZoneOffset.UTC) : to;
		LocalDate first = from == null && to == null
				? last.minusDays(Math.min(DEFAULT_DAYS, limits.maxRangeDays()) - 1L) : from;
		check(first, last);
		try {
			return transaction.execute(status -> {
				analytics.limitQueryTime(limits.queryTimeout());
				return query.apply(first, last);
			});
		}
		catch (QueryTimeoutException ex) {
			// Its message contains the SQL, so it goes no further.
			throw new ServiceException(ErrorMessages.E033);
		}
	}

	private void check(LocalDate from, LocalDate to) {
		checkDate("from", from, "to");
		checkDate("to", to, "from");
		if (from.isAfter(to)) {
			throw AppException.invalidField("from", "must not be after to");
		}
		if (ChronoUnit.DAYS.between(from, to) >= limits.maxRangeDays()) {
			throw AppException.invalidField("from",
					"must be at most " + limits.maxRangeDays() + " days before the end of the range, both days included");
		}
	}

	private static void checkDate(String field, LocalDate date, String other) {
		if (date == null) {
			throw AppException.invalidField(field, "is required if " + other + " is given");
		}
		if (date.getYear() < MIN_YEAR || date.getYear() > MAX_YEAR) {
			throw AppException.invalidField(field, "must be in the years " + MIN_YEAR + " to " + MAX_YEAR);
		}
	}

	private static Map<RunStatus, Long> byStatus(RunTotals runs) {
		Map<RunStatus, Long> counts = new EnumMap<>(RunStatus.class);
		for (RunStatus status : RunStatus.values()) {
			counts.put(status, switch (status) {
				case RUNNING -> runs.running();
				case AWAITING_APPROVAL -> runs.awaitingApproval();
				case COMPLETED -> runs.completed();
				case FAILED -> runs.failed();
				case TIMED_OUT -> runs.timedOut();
				case MAX_STEPS_REACHED -> runs.maxStepsReached();
				case CANCELLED -> runs.cancelled();
			});
		}
		return counts;
	}

	private static Double averageSteps(RunTotals runs, StepTotals steps) {
		long finished = runs.runs() - runs.running() - runs.awaitingApproval();
		return finished == 0 ? null
				: BigDecimal.valueOf(steps.finishedModelCalls())
					.divide(BigDecimal.valueOf(finished), 2, RoundingMode.HALF_UP)
					.doubleValue();
	}

}
