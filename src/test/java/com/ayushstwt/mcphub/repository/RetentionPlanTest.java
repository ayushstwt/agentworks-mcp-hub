package com.ayushstwt.mcphub.repository;

import java.time.OffsetDateTime;

import com.ayushstwt.mcphub.HubTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;

/** A batch is found with the index on the end of the runs, already in the right order. */
@HubTest
class RetentionPlanTest {

	@Autowired
	private JdbcClient jdbc;

	/** 5000 runs, spread over 2012. */
	@BeforeEach
	void addRuns() {
		jdbc.sql("""
				insert into agent (id, created_on, updated_on, is_active, is_deleted, name, slug, system_prompt, enabled)
				values (8100, now(), now(), true, false, 'Plan', 'retention-plan', 'x', true)
				""").update();
		jdbc.sql("""
				insert into agent_run (id, created_on, updated_on, is_active, is_deleted, agent_id, status, input_message,
				prompt_tokens, completion_tokens, active_ms, started_at, finished_at)
				select 810000 + n, now(), now(), true, false, 8100, 'COMPLETED', repeat('x', 200), 10, 5, n,
				timestamptz '2012-01-01T00:00:00Z' + n * interval '105 minutes',
				timestamptz '2012-01-01T00:01:00Z' + n * interval '105 minutes' from generate_series(1, 5000) n
				""").update();
		jdbc.sql("vacuum (analyze) agent_run").update();
	}

	@AfterEach
	void removeRuns() {
		jdbc.sql("delete from agent_run where id between 810001 and 815000").update();
		jdbc.sql("delete from agent where id = 8100").update();
	}

	@Test
	void aBatchIsFoundWithTheIndex() {
		String plan = String.join("\n", jdbc.sql("explain " + RetentionRepository.NEXT_BATCH)
			.param("cutoff", OffsetDateTime.parse("2012-10-01T00:00:00Z"))
			.param("limit", 200)
			.query(String.class)
			.list());

		assertThat(plan).contains("Index Scan using idx_agent_run_finished").doesNotContain("Seq Scan on agent_run", "Sort");
	}

}
