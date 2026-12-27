package com.ayushstwt.mcphub.service;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import javax.sql.DataSource;

import com.ayushstwt.mcphub.HubTest;
import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.dto.RetentionPreviewResponse;
import com.ayushstwt.mcphub.repository.AnalyticsRepository;
import com.ayushstwt.mcphub.repository.RetentionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;

/** Sweeps over {@code retention-data.sql}. The property gives this class and RetentionApiTest a database of their own. */
@HubTest
@TestPropertySource(properties = "mcphub.retention.runs-days=30")
@ExtendWith(OutputCaptureExtension.class)
class RetentionSweepTest {

	private static final List<String> TABLES = List.of("agent_run_state", "approval_request", "agent_run_step",
			"agent_run");

	/** What a sweep has to delete. */
	private static final String OLD = "between 880000101 and 880000105";

	@Autowired
	private RetentionRepository retention;

	@Autowired
	private AnalyticsRepository analytics;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private ThreadPoolTaskScheduler scheduler;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	void loadData() {
		TABLES.forEach(table -> jdbc.update("delete from " + table));
		jdbc.update("delete from agent where id = 880000000");
		new ResourceDatabasePopulator(new ClassPathResource("retention-data.sql")).execute(dataSource);
	}

	@Test
	void theDefaultDeletesNothing(CapturedOutput output) {
		List<String> before = everything();
		RetentionService off = service(0, 200, System::nanoTime);

		off.sweep();

		assertThat(everything()).isEqualTo(before);
		assertThat(output).doesNotContain("Retention deleted");
		assertThat(off.preview(null)).returns(false, RetentionPreviewResponse::enabled)
			.returns(null, RetentionPreviewResponse::cutoff);
		assertPreview(off, 0, 0, 0);
	}

	@Test
	void onlyOldFinishedRunsAreDeletedWithAllTheirChildren(CapturedOutput output) {
		List<String> expected = everythingExceptOld();
		RetentionService service = service(30, 200, System::nanoTime);
		assertPreview(service, 5, 10, 5);
		List<Long> before = counts();

		service.sweep();

		assertThat(everything()).isEqualTo(expected);
		List<Long> after = counts();
		// States, approvals, steps and runs, the last three as in the preview.
		assertThat(List.of(before.get(0) - after.get(0), before.get(1) - after.get(1), before.get(2) - after.get(2),
				before.get(3) - after.get(3)))
			.containsExactly(5L, 5L, 10L, 5L);
		assertPreview(service, 0, 0, 0);
		assertThat(output).contains("Retention deleted 5 runs in 1 batches");
		assertNothingPrivate(output);
	}

	/** The setting stays off. */
	@Test
	void thePreviewOfAPeriodIsWhatASweepWithItDeletes() {
		RetentionService off = service(0, 200, System::nanoTime);
		for (int days : new int[] { 3650, 101, 30, 7 }) {
			RetentionPreviewResponse preview = off.preview(days);
			List<Long> before = counts();

			service(days, 200, System::nanoTime).sweep();

			List<Long> after = counts();
			assertThat(preview).returns(false, RetentionPreviewResponse::enabled)
				.returns(days, RetentionPreviewResponse::runsDays)
				.returns(before.get(1) - after.get(1), RetentionPreviewResponse::approvalsToDelete)
				.returns(before.get(2) - after.get(2), RetentionPreviewResponse::stepsToDelete)
				.returns(before.get(3) - after.get(3), RetentionPreviewResponse::runsToDelete);
			assertThat(preview.runsToDelete()).isEqualTo(days < 100 ? 5 : 0);
			assertThat(preview).isNotEqualTo(off.preview(null));
		}
	}

	@Test
	void unfinishedRunsAreNeverDeletedHoweverOldTheyAre() {
		jdbc.update("update agent_run set started_at = '2001-01-01T00:00:00Z' where finished_at is null");
		// Not possible in the hub, but even then the status decides.
		jdbc.update("update agent_run set finished_at = '2001-01-01T00:00:00Z' where id in (880000106, 880000107)");

		service(7, 200, System::nanoTime).sweep();

		assertThat(jdbc.queryForList("select id from agent_run where status in ('RUNNING', 'AWAITING_APPROVAL')",
				Long.class))
			.containsExactlyInAnyOrder(880000106L, 880000107L, 880000016L, 880000017L);
		assertThat(jdbc.queryForObject("select count(*) from agent_run where id = 880000201", Long.class))
			.as("has a pending approval")
			.isEqualTo(1);
	}

	@Test
	void theCutoffIsTheStartOfAUtcDay() {
		jdbc.update("update agent_run set finished_at = '2026-05-01T00:00:00Z'");
		jdbc.update("update agent_run set finished_at = '2026-02-28T23:59:59.999999Z' where id = 880000101");
		jdbc.update("update agent_run set finished_at = '2026-03-01T00:00:00Z' where id = 880000102");
		Clock lateEvening = Clock.fixed(Instant.parse("2026-03-31T23:59:59Z"), ZoneOffset.ofHours(5));
		RetentionService service = new RetentionService(retention, analytics, properties(30, 200), transactionManager,
				lateEvening, System::nanoTime);

		assertThat(service.preview(null).cutoff()).isEqualTo("2026-03-01T00:00:00Z");
		assertPreview(service, 1, 2, 1);
		service.sweep();

		assertThat(jdbc.queryForList("select id from agent_run where id in (880000101, 880000102)", Long.class))
			.containsExactly(880000102L);
	}

	/** Every look at the time takes 20 seconds, so 30 seconds are enough for two batches. */
	@Test
	void aSweepStopsWhenItsTimeIsUpAndTheNextOneGoesOn(CapturedOutput output) {
		// Gives the old runs an order: 101 finished last.
		jdbc.update("update agent_run set finished_at = finished_at - (id - 880000100) * interval '1 day' where id " + OLD);
		AtomicLong time = new AtomicLong();
		RetentionService service = service(30, 2, () -> time.getAndAdd(Duration.ofSeconds(20).toNanos()));
		List<String> expected = everythingExceptOld();

		service.sweep();
		assertThat(oldRuns()).as("the oldest went first").containsExactly(880000101L);
		assertThat(output).contains("Retention deleted 4 runs in 2 batches, 40000 ms");

		service.sweep();
		assertThat(everything()).isEqualTo(expected);
		assertThat(output).contains("Retention deleted 1 runs in 1 batches, 20000 ms");
	}

	@Test
	void nothingIsDeletedWhileAnotherInstanceHoldsTheLock(CapturedOutput output) throws Exception {
		RetentionService service = service(30, 200, System::nanoTime);
		List<String> before = everything();

		inOtherTransaction(other -> {
			assertThat(tryLock(other)).isTrue();
			service.sweep();
			assertThat(everything()).isEqualTo(before);
			assertThat(output).contains("another instance is purging").doesNotContain("Retention deleted");
		});

		service.sweep();
		assertThat(oldRuns()).isEmpty();
	}

	@Test
	void aFailedBatchIsUndoneAndReleasesTheLock(CapturedOutput output) throws Exception {
		RetentionService service = service(30, 200, System::nanoTime);
		List<String> before = everything();
		// Postgres refuses to delete this run, after its children are already gone.
		jdbc.execute("create table retention_blocker (run_id bigint references agent_run (id))");
		try {
			jdbc.update("insert into retention_blocker values (880000103)");

			service.sweep();

			assertThat(everything()).isEqualTo(before);
			assertThat(output).contains("a batch failed: org.springframework.dao.DataIntegrityViolationException")
				.doesNotContain("Retention deleted", "retention_blocker", "still referenced", "delete from");
			assertNothingPrivate(output);
			inOtherTransaction(other -> assertThat(tryLock(other)).as("the lock is free").isTrue());
		}
		finally {
			jdbc.execute("drop table retention_blocker");
		}

		service.sweep();
		assertThat(oldRuns()).isEmpty();
	}

	@Test
	void aRunThatIsInUseIsLeftForTheNextSweep() throws Exception {
		RetentionService service = service(30, 200, System::nanoTime);

		inOtherTransaction(other -> {
			try (Statement statement = other.createStatement()) {
				statement.execute("select 1 from agent_run where id = 880000104 for update");
			}
			service.sweep();
			assertThat(oldRuns()).containsExactly(880000104L);
		});

		service.sweep();
		assertThat(oldRuns()).isEmpty();
	}

	@Test
	void theOtherSweepsHaveAThreadLeft() {
		assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(2);
	}

	private RetentionService service(int days, int batchSize, LongSupplier nanoTime) {
		return new RetentionService(retention, analytics, properties(days, batchSize), transactionManager,
				Clock.systemUTC(), nanoTime);
	}

	private static McpHubProperties properties(int days, int batchSize) {
		return new McpHubProperties("", "", null, null, null, null, null,
				new McpHubProperties.Analytics(31, Duration.ofSeconds(10)),
				new McpHubProperties.Retention(days, batchSize, Duration.ofHours(1), Duration.ofSeconds(30)));
	}

	/** Every row of the four tables with all its columns. */
	private List<String> everything() {
		return rows("true", "true");
	}

	private List<String> everythingExceptOld() {
		return rows("t.run_id not " + OLD, "t.id not " + OLD);
	}

	private List<String> rows(String ofChildren, String ofRuns) {
		return jdbc.queryForList("""
				select 'state ' || t::text from agent_run_state t where %1$s
				union all select 'approval ' || t::text from approval_request t where %1$s
				union all select 'step ' || t::text from agent_run_step t where %1$s
				union all select 'run ' || t::text from agent_run t where %2$s
				order by 1""".formatted(ofChildren, ofRuns), String.class);
	}

	private List<Long> counts() {
		return TABLES.stream().map(table -> jdbc.queryForObject("select count(*) from " + table, Long.class)).toList();
	}

	private List<Long> oldRuns() {
		return jdbc.queryForList("select id from agent_run where id " + OLD + " order by id", Long.class);
	}

	private static void assertPreview(RetentionService service, long runs, long steps, long approvals) {
		assertThat(service.preview(null)).returns(runs, RetentionPreviewResponse::runsToDelete)
			.returns(steps, RetentionPreviewResponse::stepsToDelete)
			.returns(approvals, RetentionPreviewResponse::approvalsToDelete);
	}

	private static void assertNothingPrivate(CapturedOutput output) {
		assertThat(output).doesNotContain("private-text", "880000", HubTest.ADMIN_KEY, HubTest.SECRET_KEY,
				HubTest.PROVIDER_KEY);
	}

	private static boolean tryLock(Connection connection) throws SQLException {
		try (Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery("select pg_try_advisory_xact_lock(7203116)")) {
			return result.next() && result.getBoolean(1);
		}
	}

	private void inOtherTransaction(Work work) throws Exception {
		try (Connection connection = dataSource.getConnection()) {
			connection.setAutoCommit(false);
			try {
				work.with(connection);
			}
			finally {
				connection.rollback();
				connection.setAutoCommit(true);
			}
		}
	}

	private interface Work {

		void with(Connection connection) throws Exception;

	}

}
