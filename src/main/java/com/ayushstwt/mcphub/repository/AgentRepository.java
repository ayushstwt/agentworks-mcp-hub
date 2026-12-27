package com.ayushstwt.mcphub.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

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

	/** Also of deleted agents. */
	@Query(value = "select id as id, name as name from agent where id in (:ids)", nativeQuery = true)
	List<AgentName> findNames(Collection<Long> ids);

	/** The names by id, also of deleted agents. */
	default Map<Long, String> findNamesEvenIfDeleted(Collection<Long> ids) {
		return ids.isEmpty() ? Map.of()
				: findNames(ids).stream().collect(Collectors.toMap(AgentName::getId, AgentName::getName));
	}

	interface AgentName {

		Long getId();

		String getName();

	}

	/** Keeps two requests from replacing the agent's tools at the same time. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select a from Agent a where a.id = :id")
	Optional<Agent> lockById(Long id);

}
