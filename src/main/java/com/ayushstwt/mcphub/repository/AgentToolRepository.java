package com.ayushstwt.mcphub.repository;

import java.util.Collection;
import java.util.List;

import com.ayushstwt.mcphub.entity.AgentTool;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AgentToolRepository extends JpaRepository<AgentTool, Long> {

	/** With tools and servers loaded. */
	@Query("""
			select a from AgentTool a join fetch a.tool t join fetch t.server s
			where a.agent.id in :agentIds
			order by s.slug, t.name, t.id
			""")
	List<AgentTool> findByAgentIds(Collection<Long> agentIds);

	@Modifying
	@Query("delete from AgentTool a where a.agent.id = :agentId")
	void deleteByAgentId(Long agentId);

	@Modifying
	@Query("delete from AgentTool a where a.tool.id in :toolIds")
	void deleteByToolIds(Collection<Long> toolIds);

}
