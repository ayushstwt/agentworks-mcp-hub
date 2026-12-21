package com.ayushstwt.mcphub.repository;

import java.util.Optional;

import com.ayushstwt.mcphub.entity.Agent;
import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AgentRepository extends JpaRepository<Agent, Long> {

	boolean existsBySlugAndIdNot(String slug, Long id);

	/** Also of a deleted agent. */
	@Query(value = "select name from agent where id = :id", nativeQuery = true)
	String findNameEvenIfDeleted(Long id);

	/** Keeps two requests from replacing the agent's tools at the same time. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select a from Agent a where a.id = :id")
	Optional<Agent> lockById(Long id);

}
