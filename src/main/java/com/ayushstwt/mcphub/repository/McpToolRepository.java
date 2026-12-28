package com.ayushstwt.mcphub.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.ayushstwt.mcphub.entity.McpTool;
import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface McpToolRepository extends JpaRepository<McpTool, Long> {

	/** All tools ever seen on the server, including removed ones. */
	List<McpTool> findByServerId(Long serverId);

	/** Like {@link #findByServerId}, but nobody else can change the tools until the transaction ends. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select t from McpTool t where t.server.id = :serverId order by t.id")
	List<McpTool> lockByServerId(Long serverId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select t from McpTool t where t.id in :ids order by t.id")
	List<McpTool> lockByIds(Collection<Long> ids);

	/** What the agent may use right now, with the servers loaded. */
	@Query("""
			select t from McpTool t join fetch t.server s
			where t.id in (select a.tool.id from AgentTool a where a.agent.id = :agentId)
			and t.removedAt is null and t.riskLevel <> com.ayushstwt.mcphub.constants.ToolRiskLevel.UNCLASSIFIED
			order by s.id, t.id
			""")
	List<McpTool> findUsableByAgentId(Long agentId);

	/** The tool with its server loaded, if the agent may use it right now. */
	@Query("""
			select t from McpTool t join fetch t.server s
			where t.id = :toolId and t.id in (select a.tool.id from AgentTool a where a.agent.id = :agentId)
			and t.removedAt is null and t.riskLevel <> com.ayushstwt.mcphub.constants.ToolRiskLevel.UNCLASSIFIED
			""")
	Optional<McpTool> findUsable(Long agentId, Long toolId);

	long countByServerIdAndRemovedAtIsNull(Long serverId);

	@Query("""
			select t.server.id as serverId, count(t) as toolCount from McpTool t
			where t.server.id in :serverIds and t.removedAt is null
			group by t.server.id
			""")
	List<ToolCount> countOffered(Collection<Long> serverIds);

	/**
	 * @param namePattern lowercase LIKE pattern with backslash as the escape character
	 * @param includeRemoved whether to also return tools that their server no longer offers
	 */
	@Query(value = """
			select t from McpTool t join fetch t.server s
			where (:includeRemoved = true or t.removedAt is null)
			and (:serverId is null or s.id = :serverId)
			and lower(t.name) like :namePattern escape '\\'
			order by s.slug, t.name, t.id
			""", countQuery = """
			select count(t) from McpTool t
			where (:includeRemoved = true or t.removedAt is null)
			and (:serverId is null or t.server.id = :serverId)
			and lower(t.name) like :namePattern escape '\\'
			""")
	Page<McpTool> search(Long serverId, String namePattern, boolean includeRemoved, Pageable pageable);

	@Modifying
	@Query("update McpTool t set t.deleted = true, t.updatedOn = :now where t.server.id = :serverId")
	void softDeleteByServerId(Long serverId, Instant now);

	interface ToolCount {

		Long getServerId();

		long getToolCount();

	}

}
