package com.ayushstwt.mcphub.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.OptionalInt;
import java.util.function.LongSupplier;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.dto.RetentionPreviewResponse;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.repository.AnalyticsRepository;
import com.ayushstwt.mcphub.repository.RetentionRepository;
import com.ayushstwt.mcphub.repository.RetentionRepository.Due;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Deletes old finished runs in small transactions. Only counts may be logged, never ids or texts. */
@Slf4j
@Service
public class RetentionService {

	private final RetentionRepository retention;

	private final AnalyticsRepository analytics;

	private final McpHubProperties.Retention limits;

	private final Duration previewTimeout;

	private final TransactionTemplate batch;

	private final TransactionTemplate reading;

	private final Clock clock;

	private final LongSupplier nanoTime;

	@Autowired
	public RetentionService(RetentionRepository retention, AnalyticsRepository analytics, McpHubProperties properties,
			PlatformTransactionManager transactionManager) {
		this(retention, analytics, properties, transactionManager, Clock.systemUTC(), System::nanoTime);
	}

	RetentionService(RetentionRepository retention, AnalyticsRepository analytics, McpHubProperties properties,
			PlatformTransactionManager transactionManager, Clock clock, LongSupplier nanoTime) {
		this.retention = retention;
		this.analytics = analytics;
		this.limits = properties.retention();
		this.previewTimeout = properties.analytics().queryTimeout();
		this.batch = new TransactionTemplate(transactionManager);
		this.reading = new TransactionTemplate(transactionManager);
		this.reading.setReadOnly(true);
		// The counts and the oldest run belong to the same data.
		this.reading.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
		this.clock = clock;
		this.nanoTime = nanoTime;
	}

	/**
	 * Deletes nothing.
	 *
	 * @param days what to calculate with, or null for the configured days
	 */
	public RetentionPreviewResponse preview(Integer days) {
		int runsDays = days == null ? limits.runsDays() : days;
		Instant cutoff = runsDays > 0 ? cutoff(runsDays) : null;
		try {
			return reading.execute(status -> {
				analytics.limitQueryTime(previewTimeout);
				Due due = cutoff == null ? new Due(0, 0, 0) : retention.countDue(cutoff);
				return new RetentionPreviewResponse(limits.enabled(), runsDays, cutoff, due.runs(), due.steps(),
						due.approvals(), analytics.oldestRunStart().orElse(null));
			});
		}
		catch (QueryTimeoutException ex) {
			// Its message contains the SQL, so it goes no further.
			throw new ServiceException(ErrorMessages.E034);
		}
	}

	/**
	 * Deletes batches until nothing is due, the time is up, a batch fails or another instance is
	 * purging. The time is checked between batches, so the last one can take longer.
	 */
	public void sweep() {
		if (!limits.enabled()) {
			return;
		}
		Instant cutoff = cutoff(limits.runsDays());
		long start = nanoTime.getAsLong();
		int runs = 0;
		int batches = 0;
		long elapsed = 0;
		try {
			while (elapsed < limits.maxTimePerSweep().toNanos() && !Thread.currentThread().isInterrupted()) {
				OptionalInt deleted = batch.execute(status -> deleteBatch(cutoff));
				if (deleted.isEmpty()) {
					log.info("The retention sweep stopped, because another instance is purging");
					break;
				}
				elapsed = nanoTime.getAsLong() - start;
				if (deleted.getAsInt() > 0) {
					runs += deleted.getAsInt();
					batches++;
				}
				if (deleted.getAsInt() < limits.batchSize()) {
					break;
				}
			}
		}
		catch (RuntimeException ex) {
			// Messages of database errors can contain ids and content, so only the type is logged.
			log.error("The retention sweep stopped, because a batch failed: {}", ex.getClass().getName());
		}
		if (batches > 0) {
			log.info("Retention deleted {} runs in {} batches, {} ms", runs, batches,
					Duration.ofNanos(elapsed).toMillis());
		}
	}

	/** Empty if another instance is purging. The lock ends with the transaction, however that ends. */
	private OptionalInt deleteBatch(Instant cutoff) {
		if (!retention.tryLock()) {
			return OptionalInt.empty();
		}
		// No single statement may take longer than a whole sweep.
		analytics.limitQueryTime(limits.maxTimePerSweep());
		return OptionalInt.of(retention.deleteBatch(cutoff, limits.batchSize()));
	}

	/** The start of a UTC day, so that whole days of analytics go at once. */
	private Instant cutoff(int days) {
		return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC)
			.minusDays(days)
			.atStartOfDay()
			.toInstant(ZoneOffset.UTC);
	}

}
