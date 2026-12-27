package com.ayushstwt.mcphub.repository;

import com.ayushstwt.mcphub.HubTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;

/** The newest runs of all agents are read from the index, already in the right order. */
@HubTest
class RunListPlanTest {

	private static final String LIST = """
			explain (analyze, buffers) select r.* from agent_run r where r.is_deleted = false %s
			order by r.started_at desc, r.id desc offset 0 rows fetch first 20 rows only""";

	@Autowired
	private JdbcClient jdbc;

	/** 5000 runs of 5 agents, spread over 2013. */
	@BeforeEach
	void addRuns() {
		jdbc.sql("""
				insert into agent (id, created_on, updated_on, is_active, is_deleted, name, slug, system_prompt, enabled)
				select 8200 + n, now(), now(), true, false, 'Plan', 'run-list-plan-' || n, 'x', true
				from generate_series(1, 5) n
				""").update();
		jdbc.sql("""
				insert into agent_run (id, created_on, updated_on, is_active, is_deleted, agent_id, status, input_message,
				prompt_tokens, completion_tokens, active_ms, started_at)
				select 820000 + n, now(), now(), true, false, 8201 + n % 5, 'COMPLETED', repeat('x', 200), 10, 5, n,
				timestamptz '2013-01-01T00:00:00Z' + n * interval '105 minutes' from generate_series(1, 5000) n
				""").update();
		jdbc.sql("vacuum (analyze) agent_run").update();
	}

	@AfterEach
	void removeRuns() {
		jdbc.sql("delete from agent_run where id between 820001 and 825000").update();
		jdbc.sql("delete from agent where id between 8201 and 8205").update();
	}

	@Test
	void aPageIsReadInTheOrderOfTheIndex() {
		for (String filter : new String[] { "",
				"and r.started_at >= '2013-06-01T00:00:00Z' and r.started_at < '2013-06-08T00:00:00Z'" }) {
			String plan = String.join("\n", jdbc.sql(LIST.formatted(filter)).query(String.class).list());

			assertThat(plan).contains("Index Scan Backward using idx_agent_run_started")
				.doesNotContain("Seq Scan", "Sort");
		}
	}

}
