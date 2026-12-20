package com.ayushstwt.mcphub.repository;

import java.util.List;

import com.ayushstwt.mcphub.entity.McpServer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface McpServerRepository extends JpaRepository<McpServer, Long> {

	@Query("select s.authSecretEncrypted from McpServer s where s.authSecretEncrypted is not null")
	List<String> findEncryptedSecrets();

	/** Whether a server other than the one with this id uses the name or the slug. */
	@Query("select count(s) > 0 from McpServer s where (s.name = :name or s.slug = :slug) and s.id <> :exceptId")
	boolean isNameOrSlugTaken(String name, String slug, long exceptId);

}
