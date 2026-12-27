package com.ayushstwt.mcphub.repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Finds, counts and really deletes old runs. Uses plain JDBC, because Hibernate would log the messages
 * of failed queries, and because rows that are marked as deleted have to go, too.
 */
@Repository
@RequiredArgsConstructor
public class RetentionRepository {

	/** Lists the statuses that may go, so that one that is added later is kept until somebody decides. */
	private static final String DUE = """
			r.finished_at < :cutoff
			and r.status in ('COMPLETED', 'FAILED', 'TIMED_OUT', 'MAX_STEPS_REACHED', 'CANCELLED')
			and not exists (select 1 from approval_request a where a.run_id = r.id and a.status = 'PENDING')""";

	/** Nothing can be added to a run while its row is locked. Rows that somebody else uses are left for later. */
	static final String NEXT_BATCH = """
			select r.id from agent_run r where %s
			order by r.finished_at, r.id limit :limit for update of r skip locked
			""".formatted(DUE);

	private static final String COUNT_DUE = """
			with due as materialized (select r.id from agent_run r where %s)
			select (select count(*) from due) as runs,
			(select count(*) from agent_run_step s join due d on d.id = s.run_id) as steps,
			(select count(*) from approval_request a join due d on d.id = a.run_id) as approvals
			""".formatted(DUE);

	/** The run comes last, because the others refer to it. */
	private static final List<String> DELETES = List.of("delete from agent_run_state where run_id = any(:ids)",
			"delete from approval_request where run_id = any(:ids)",
			"delete from agent_run_step where run_id = any(:ids)", "delete from agent_run where id = any(:ids)");

	private final JdbcClient jdbc;

	public record Due(long runs, long steps, long approvals) {
	}

	/** Until the end of the transaction. False if another instance has the lock. */
	public boolean tryLock() {
		return jdbc.sql("select pg_try_advisory_xact_lock(7203116)").query(Boolean.class).single();
	}

	/** Deletes the runs that finished first, with everything that belongs to them. Returns the number of runs. */
	public int deleteBatch(Instant cutoff, int limit) {
		Long[] ids = jdbc.sql(NEXT_BATCH)
			.param("cutoff", cutoff.atOffset(ZoneOffset.UTC))
			.param("limit", limit)
			.query(Long.class)
			.list()
			.toArray(Long[]::new);
		if (ids.length > 0) {
			DELETES.forEach(delete -> jdbc.sql(delete).param("ids", ids).update());
		}
		return ids.length;
	}

	public Due countDue(Instant cutoff) {
		return jdbc.sql(COUNT_DUE).param("cutoff", cutoff.atOffset(ZoneOffset.UTC)).query(Due.class).single();
	}

}
