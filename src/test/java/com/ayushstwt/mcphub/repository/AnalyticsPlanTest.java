package com.ayushstwt.mcphub.repository;

import java.time.OffsetDateTime;

import com.ayushstwt.mcphub.HubTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Finding the runs of a range uses an index, although there is none that starts with the time. Postgres
 * 18 can search the index on agent and time once per agent ("skip scan"), older versions cannot. With
 * many agents and few runs, reading the whole table is as cheap, so the numbers here matter.
 */
@HubTest
class AnalyticsPlanTest {

	@Autowired
	private JdbcClient jdbc;

	/** 5000 runs of 5 agents, spread over 2011. */
	@BeforeEach
	void addRuns() {
		jdbc.sql("""
				insert into agent (id, created_on, updated_on, is_active, is_deleted, name, slug, system_prompt, enabled)
				select 8000 + n, now(), now(), true, false, 'Plan', 'plan-' || n, 'x', true from generate_series(1, 5) n
				""").update();
		jdbc.sql("""
				insert into agent_run (id, created_on, updated_on, is_active, is_deleted, agent_id, status, input_message,
				prompt_tokens, completion_tokens, active_ms, started_at)
				select 800000 + n, now(), now(), true, false, 8001 + n % 5, 'COMPLETED', repeat('x', 200), 10, 5, n,
				timestamptz '2011-01-01T00:00:00Z' + n * interval '105 minutes' from generate_series(1, 5000) n
				""").update();
		jdbc.sql("vacuum (analyze) agent_run").update();
	}

	@AfterEach
	void removeRuns() {
		jdbc.sql("delete from agent_run where id > 800000").update();
		jdbc.sql("delete from agent where id between 8001 and 8005").update();
	}

	@Test
	void theRunsOfAWeekAreFoundWithAnIndex() {
		String plan = String.join("\n", jdbc.sql("explain (analyze, buffers) " + AnalyticsRepository.RUN_TOTALS)
			.param("start", OffsetDateTime.parse("2011-06-01T00:00:00Z"))
			.param("end", OffsetDateTime.parse("2011-06-08T00:00:00Z"))
			.query(String.class)
			.list());

		System.out.println(plan);
		assertThat(plan).contains("idx_agent_run_agent_started", "Index Cond: ((started_at >=")
			.doesNotContain("Seq Scan");
	}

}
