package com.ayushstwt.mcphub.repository;

import java.util.Optional;

import com.ayushstwt.mcphub.entity.AgentRunState;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AgentRunStateRepository extends JpaRepository<AgentRunState, Long> {

	Optional<AgentRunState> findByRunId(Long runId);

	@Modifying
	@Query("delete from AgentRunState s where s.run.id = :runId")
	void deleteByRunId(Long runId);

	/** Deletes what belongs to runs that are not paused any more. */
	@Modifying
	@Query("""
			delete from AgentRunState s where s.run.id in (select r.id from AgentRun r
			where r.status <> com.ayushstwt.mcphub.constants.RunStatus.AWAITING_APPROVAL)
			""")
	int deleteLeftovers();

}
