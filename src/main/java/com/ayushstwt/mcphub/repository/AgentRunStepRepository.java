package com.ayushstwt.mcphub.repository;

import java.util.List;

import com.ayushstwt.mcphub.entity.AgentRunStep;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AgentRunStepRepository extends JpaRepository<AgentRunStep, Long> {

	List<AgentRunStep> findByRunIdOrderBySeq(Long runId);

	@Query("select coalesce(max(s.seq), 0) from AgentRunStep s where s.run.id = :runId")
	int findLastSeq(Long runId);

}
