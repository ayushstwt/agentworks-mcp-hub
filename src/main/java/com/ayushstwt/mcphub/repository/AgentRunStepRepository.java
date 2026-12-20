package com.ayushstwt.mcphub.repository;

import java.util.List;

import com.ayushstwt.mcphub.entity.AgentRunStep;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentRunStepRepository extends JpaRepository<AgentRunStep, Long> {

	List<AgentRunStep> findByRunIdOrderBySeq(Long runId);

}
