package com.ayushstwt.mcphub.repository;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import com.ayushstwt.mcphub.dto.AgentAnalyticsResponse;
import com.ayushstwt.mcphub.dto.AnalyticsSummaryResponse.ApprovalSummary;
import com.ayushstwt.mcphub.dto.DailyAnalyticsResponse;
import com.ayushstwt.mcphub.dto.ToolAnalyticsResponse;
import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Repository;

/**
 * Aggregates runs, steps and approvals in the database. Steps and approvals count for the time their
 * run started. Uses plain JDBC, because Hibernate would log the messages of failed queries. No query
 * may read a column that contains text of users, models or tools.
 */
@Repository
@RequiredArgsConstructor
public class AnalyticsRepository {

	/** On the bare column, so that an index can be used. */
	private static final String IN_RANGE = "r.started_at >= :start and r.started_at < :end and r.is_deleted = false";

	private static final String FINISHED = "r.status not in ('RUNNING', 'AWAITING_APPROVAL')";

	private static final String UNSUCCESSFUL = "r.status in ('FAILED', 'TIMED_OUT', 'MAX_STEPS_REACHED')";

	/** A run that was cut off (E026) has no reliable time, and neither has one from before it was recorded. */
	private static final String MEASURED = FINISHED
			+ " and r.active_ms > 0 and r.error_code is distinct from 'E026'";

	private static final String SUCCESS_RATE = """
			cast(round(cast(count(*) filter (where r.status = 'COMPLETED') as numeric)
			/ nullif(count(*) filter (where r.status = 'COMPLETED' or %s), 0), 4) as double precision)"""
		.formatted(UNSUCCESSFUL);

	private static final String BY_ADMIN = "a.decided_by = 'admin' and a.status in ('APPROVED', 'DENIED')";

	private static final String WAIT_MS = "extract(epoch from a.decided_at - a.requested_at) * 1000";

	/** Whatever the time zone of the session is. */
	private static final String UTC_DAY = "cast(r.started_at at time zone 'UTC' as date)";

	static final String RUN_TOTALS = """
			select count(*) as runs,
			count(*) filter (where r.status = 'RUNNING') as running,
			count(*) filter (where r.status = 'AWAITING_APPROVAL') as awaiting_approval,
			count(*) filter (where r.status = 'COMPLETED') as completed,
			count(*) filter (where r.status = 'FAILED') as failed,
			count(*) filter (where r.status = 'TIMED_OUT') as timed_out,
			count(*) filter (where r.status = 'MAX_STEPS_REACHED') as max_steps_reached,
			count(*) filter (where r.status = 'CANCELLED') as cancelled,
			%1$s as success_rate,
			count(*) filter (where %2$s) as measured,
			cast(round(avg(r.active_ms) filter (where %2$s)) as bigint) as average_duration_ms,
			cast(round(cast(percentile_cont(0.95) within group (order by r.active_ms)
			filter (where %2$s) as numeric)) as bigint) as p95_duration_ms,
			coalesce(sum(r.prompt_tokens), 0) as prompt_tokens,
			coalesce(sum(r.completion_tokens), 0) as completion_tokens
			from agent_run r where %3$s
			""".formatted(SUCCESS_RATE, MEASURED, IN_RANGE);

	private static final String STEP_TOTALS = """
			select count(*) filter (where s.type = 'MODEL_CALL' and %s) as finished_model_calls,
			count(*) filter (where s.type = 'TOOL_CALL') as tool_calls,
			count(*) filter (where s.type = 'TOOL_CALL' and s.outcome = 'ERROR') as tool_errors,
			count(*) filter (where s.type = 'TOOL_CALL' and s.outcome = 'DENIED') as tool_denied
			from agent_run r join agent_run_step s on s.run_id = r.id and s.is_deleted = false where %s
			""".formatted(FINISHED, IN_RANGE);

	private static final String APPROVAL_TOTALS = """
			select count(*) as requested,
			count(*) filter (where a.status = 'APPROVED') as approved,
			count(*) filter (where a.status = 'DENIED') as denied,
			count(*) filter (where a.status = 'DENIED' and a.decided_by = 'system') as denied_by_hub,
			count(*) filter (where a.status = 'PENDING') as pending,
			count(*) filter (where a.status = 'EXPIRED') as expired,
			count(*) filter (where a.status = 'CANCELLED') as cancelled,
			cast(round(cast(percentile_cont(0.5) within group (order by %1$s)
			filter (where %2$s) as numeric)) as bigint) as median_wait_ms,
			cast(round(cast(percentile_cont(0.95) within group (order by %1$s)
			filter (where %2$s) as numeric)) as bigint) as p95_wait_ms
			from agent_run r join approval_request a on a.run_id = r.id and a.is_deleted = false where %3$s
			""".formatted(WAIT_MS, BY_ADMIN, IN_RANGE);

	private static final String AWAITING_NOW = """
			select count(*) from agent_run where status = 'AWAITING_APPROVAL' and is_deleted = false
			""";

	/** Looks up the first run of each agent, because no index starts with the time. Deleted agents still have rows. */
	private static final String OLDEST_START = """
			select min(o.started_at) from agent g cross join lateral (
			select r.started_at from agent_run r where r.agent_id = g.id and r.is_deleted = false
			order by r.started_at limit 1) o
			""";

	/** Adds whole days to a date. A series of timestamps would depend on the time zone of the session. */
	private static final String DAILY = """
			with days as (
			select cast(:from as date) + n as day from generate_series(0, cast(:days as integer) - 1) n
			), runs as (
			select %1$s as day, count(*) as runs,
			count(*) filter (where r.status = 'COMPLETED') as completed,
			count(*) filter (where %2$s) as failed,
			sum(r.prompt_tokens) as prompt_tokens, sum(r.completion_tokens) as completion_tokens
			from agent_run r where %3$s group by 1
			), calls as (
			select %1$s as day, count(*) as calls
			from agent_run r join agent_run_step s on s.run_id = r.id and s.is_deleted = false
			where %3$s and s.type = 'TOOL_CALL' group by 1
			), approvals as (
			select %1$s as day, count(*) as requested
			from agent_run r join approval_request a on a.run_id = r.id and a.is_deleted = false
			where %3$s group by 1
			)
			select d.day as date, coalesce(r.runs, 0) as runs, coalesce(r.completed, 0) as completed,
			coalesce(r.failed, 0) as failed, coalesce(r.prompt_tokens, 0) as prompt_tokens,
			coalesce(r.completion_tokens, 0) as completion_tokens, coalesce(c.calls, 0) as tool_calls,
			coalesce(a.requested, 0) as approvals_requested
			from days d left join runs r on r.day = d.day left join calls c on c.day = d.day
			left join approvals a on a.day = d.day
			order by d.day
			""".formatted(UTC_DAY, UNSUCCESSFUL, IN_RANGE);

	/** Without a tool id the name is text of the model, which must not get out. */
	private static final String TOOLS = """
			with calls as (
			select case when s.tool_id is null then '[unknown tool]' else s.tool_name end as tool, count(*) as calls,
			count(*) filter (where s.outcome = 'ERROR') as errors,
			count(*) filter (where s.outcome = 'DENIED') as denied,
			cast(round(cast(count(*) filter (where s.outcome = 'ERROR') as numeric)
			/ nullif(count(*) filter (where s.outcome in ('SUCCESS', 'ERROR')), 0), 4) as double precision)
			as error_rate,
			cast(round(avg(s.duration_ms) filter (where s.outcome in ('SUCCESS', 'ERROR'))) as bigint)
			as average_duration_ms
			from agent_run r join agent_run_step s on s.run_id = r.id and s.is_deleted = false
			where %1$s and s.type = 'TOOL_CALL' group by 1
			), approvals as (
			select a.tool_name as tool, count(*) as requested
			from agent_run r join approval_request a on a.run_id = r.id and a.is_deleted = false
			where %1$s group by 1
			), tools as (
			select coalesce(c.tool, a.tool) as tool, coalesce(c.calls, 0) as calls, coalesce(c.errors, 0) as errors,
			coalesce(c.denied, 0) as denied, c.error_rate, c.average_duration_ms,
			coalesce(a.requested, 0) as needed_approval
			from calls c full join approvals a on a.tool = c.tool
			)
			select * from tools t order by t.calls desc, t.tool collate "C" limit :limit
			""".formatted(IN_RANGE);

	/** Each table is grouped on its own first, so that no join can multiply the numbers of another. */
	private static final String AGENTS = """
			with runs as (
			select r.agent_id, count(*) as runs, count(*) filter (where %1$s) as finished, %2$s as success_rate,
			sum(r.prompt_tokens) as prompt_tokens, sum(r.completion_tokens) as completion_tokens
			from agent_run r where %3$s group by r.agent_id
			), steps as (
			select r.agent_id, count(*) as model_calls
			from agent_run r join agent_run_step s on s.run_id = r.id and s.is_deleted = false
			where %3$s and %1$s and s.type = 'MODEL_CALL' group by r.agent_id
			), approvals as (
			select r.agent_id, count(*) as requested,
			cast(round(cast(count(*) filter (where %4$s and a.status = 'DENIED') as numeric)
			/ nullif(count(*) filter (where %4$s), 0), 4) as double precision) as denial_rate
			from agent_run r join approval_request a on a.run_id = r.id and a.is_deleted = false
			where %3$s group by r.agent_id
			)
			select r.agent_id, g.name as agent_name, r.runs, r.success_rate,
			cast(round(cast(coalesce(s.model_calls, 0) as numeric) / nullif(r.finished, 0), 2) as double precision)
			as average_steps,
			r.prompt_tokens, r.completion_tokens, coalesce(a.requested, 0) as approvals_requested,
			a.denial_rate as approval_denial_rate
			from runs r join agent g on g.id = r.agent_id
			left join steps s on s.agent_id = r.agent_id left join approvals a on a.agent_id = r.agent_id
			order by r.runs desc, r.agent_id limit :limit
			""".formatted(FINISHED, SUCCESS_RATE, IN_RANGE, BY_ADMIN);

	private final JdbcClient jdbc;

	public record RunTotals(long runs, long running, long awaitingApproval, long completed, long failed, long timedOut,
			long maxStepsReached, long cancelled, Double successRate, long measured, Long averageDurationMs,
			Long p95DurationMs, long promptTokens, long completionTokens) {
	}

	/** @param finishedModelCalls only of finished runs */
	public record StepTotals(long finishedModelCalls, long toolCalls, long toolErrors, long toolDenied) {
	}

	/** Makes Postgres stop every later query of this transaction that takes longer. */
	public void limitQueryTime(Duration timeout) {
		jdbc.sql("select set_config('statement_timeout', :millis, true)")
			.param("millis", Long.toString(timeout.toMillis()))
			.query(String.class)
			.single();
	}

	public RunTotals runTotals(LocalDate from, LocalDate to) {
		return inRange(RUN_TOTALS, from, to).query(RunTotals.class).single();
	}

	public StepTotals stepTotals(LocalDate from, LocalDate to) {
		return inRange(STEP_TOTALS, from, to).query(StepTotals.class).single();
	}

	public ApprovalSummary approvalTotals(LocalDate from, LocalDate to) {
		return inRange(APPROVAL_TOTALS, from, to).query(ApprovalSummary.class).single();
	}

	public long countAwaitingApproval() {
		return jdbc.sql(AWAITING_NOW).query(Long.class).single();
	}

	/** Of all runs, whatever their status is. Empty if there are none. */
	public Optional<Instant> oldestRunStart() {
		return jdbc.sql(OLDEST_START)
			.query((row, number) -> Optional.ofNullable(row.getObject(1, OffsetDateTime.class))
				.map(OffsetDateTime::toInstant))
			.single();
	}

	public List<DailyAnalyticsResponse> daily(LocalDate from, LocalDate to) {
		return inRange(DAILY, from, to).param("from", from)
			.param("days", ChronoUnit.DAYS.between(from, to) + 1)
			.query(DailyAnalyticsResponse.class)
			.list();
	}

	public List<ToolAnalyticsResponse> tools(LocalDate from, LocalDate to, int limit) {
		return inRange(TOOLS, from, to).param("limit", limit).query(ToolAnalyticsResponse.class).list();
	}

	public List<AgentAnalyticsResponse> agents(LocalDate from, LocalDate to, int limit) {
		return inRange(AGENTS, from, to).param("limit", limit).query(AgentAnalyticsResponse.class).list();
	}

	/** From the start of the first UTC day until before the start of the day after the last. */
	private StatementSpec inRange(String sql, LocalDate from, LocalDate to) {
		return jdbc.sql(sql)
			.param("start", from.atStartOfDay().atOffset(ZoneOffset.UTC))
			.param("end", to.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC));
	}

}
