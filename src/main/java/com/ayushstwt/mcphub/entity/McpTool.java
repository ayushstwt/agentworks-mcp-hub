package com.ayushstwt.mcphub.entity;

import java.time.Instant;
import java.util.Map;
import java.util.regex.Pattern;

import com.ayushstwt.mcphub.constants.ToolResetReason;
import com.ayushstwt.mcphub.constants.ToolRiskLevel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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

	/** Longer names are not reliably repeated by models. */
	public static final int MAX_QUALIFIED_NAME = 64;

	private static final Pattern USABLE_NAME = Pattern.compile("[A-Za-z0-9_.-]{1," + MAX_QUALIFIED_NAME + "}");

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

	@Enumerated(EnumType.STRING)
	@Column(name = "risk_level", nullable = false, length = 16)
	private ToolRiskLevel riskLevel = ToolRiskLevel.UNCLASSIFIED;

	/** Null for tools found by an earlier version or at another address, until their server is refreshed. */
	@Column(name = "definition_hash", length = 64)
	private String definitionHash;

	/** When the hub took the risk level away, or null if it never did or the tool was classified since. */
	@Column(name = "reset_at")
	private Instant resetAt;

	/** Null exactly if {@link #resetAt} is null. */
	@Enumerated(EnumType.STRING)
	@Column(name = "reset_reason", length = 40)
	private ToolResetReason resetReason;

	/** Unique, because slugs are unique and contain no dots. Needs the server to be loaded. */
	public String getQualifiedName() {
		return server.getSlug() + "." + name;
	}

	/** Whether models accept the qualified name. */
	public boolean hasUsableName() {
		return USABLE_NAME.matcher(getQualifiedName()).matches();
	}

}
