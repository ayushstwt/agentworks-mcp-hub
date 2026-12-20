package com.ayushstwt.mcphub.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import com.ayushstwt.mcphub.entity.McpTool;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface McpToolRepository extends JpaRepository<McpTool, Long> {

	/** All tools ever seen on the server, including removed ones. */
	List<McpTool> findByServerId(Long serverId);

	long countByServerIdAndRemovedAtIsNull(Long serverId);

	@Query("""
			select t.server.id as serverId, count(t) as toolCount from McpTool t
			where t.server.id in :serverIds and t.removedAt is null
			group by t.server.id
			""")
	List<ToolCount> countOffered(Collection<Long> serverIds);

	/** @param namePattern lowercase LIKE pattern with backslash as the escape character */
	@Query(value = """
			select t from McpTool t join fetch t.server s
			where t.removedAt is null
			and (:serverId is null or s.id = :serverId)
			and lower(t.name) like :namePattern escape '\\'
			order by s.slug, t.name, t.id
			""", countQuery = """
			select count(t) from McpTool t
			where t.removedAt is null
			and (:serverId is null or t.server.id = :serverId)
			and lower(t.name) like :namePattern escape '\\'
			""")
	Page<McpTool> search(Long serverId, String namePattern, Pageable pageable);

	@Modifying
	@Query("update McpTool t set t.deleted = true, t.updatedOn = :now where t.server.id = :serverId")
	void softDeleteByServerId(Long serverId, Instant now);

	interface ToolCount {

		Long getServerId();

		long getToolCount();

	}

}
