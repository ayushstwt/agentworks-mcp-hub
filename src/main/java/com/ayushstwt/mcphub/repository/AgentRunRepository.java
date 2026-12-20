package com.ayushstwt.mcphub.repository;

import java.time.Instant;

import com.ayushstwt.mcphub.entity.AgentRun;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AgentRunRepository extends JpaRepository<AgentRun, Long> {

	Page<AgentRun> findByAgentId(Long agentId, Pageable pageable);

	/** Ends runs that were started before the given time and never finished. */
	@Modifying
	@Query("""
			update AgentRun r set r.status = com.ayushstwt.mcphub.constants.RunStatus.FAILED,
			r.errorCode = :errorCode, r.finishedAt = :now, r.updatedOn = :now
			where r.status = com.ayushstwt.mcphub.constants.RunStatus.RUNNING and r.startedAt < :startedBefore
			""")
	int failStale(Instant startedBefore, String errorCode, Instant now);

}
