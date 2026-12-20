package com.ayushstwt.mcphub.entity;

import java.time.Instant;
import java.util.Map;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

/** A tool as described by its server. The texts and the schema are untrusted. */
@Getter
@Setter
@Entity
@Table(name = "mcp_tool")
@SQLRestriction("is_deleted = false")
public class McpTool extends BaseEntity {

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "server_id", nullable = false, updatable = false)
	private McpServer server;

	@Column(nullable = false, updatable = false)
	private String name;

	private String title;

	@Column(columnDefinition = "text")
	private String description;

	@Column(name = "description_truncated", nullable = false)
	private boolean descriptionTruncated;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "input_schema", nullable = false)
	private Map<String, Object> inputSchema;

	/** When the tool first appeared, or reappeared after it had been removed. */
	@Column(name = "discovered_at", nullable = false)
	private Instant discoveredAt;

	/** When the server stopped offering the tool, or null while it is offered. */
	@Column(name = "removed_at")
	private Instant removedAt;

}
