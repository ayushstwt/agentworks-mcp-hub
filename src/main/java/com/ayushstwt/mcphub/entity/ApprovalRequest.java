package com.ayushstwt.mcphub.entity;

import java.time.Instant;

import com.ayushstwt.mcphub.constants.ApprovalStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

/**
 * Asks a person about one tool call of one reply, and is only valid for exactly that call. Outlives
 * the tool, so only the id of {@link #getTool()} may be used.
 */
@Getter
@Setter
@Entity
@Table(name = "approval_request")
@SQLRestriction("is_deleted = false")
public class ApprovalRequest extends BaseEntity {

	/** The only admin there is so far. */
	public static final String ADMIN = "admin";

	/** Decided by the hub itself. */
	public static final String SYSTEM = "system";

	public static final int MAX_REASON_LENGTH = 500;

	@Version
	@Column(nullable = false)
	private long version;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "run_id", nullable = false, updatable = false)
	private AgentRun run;

	/** The model call that asked for the tool. */
	@Column(name = "step_seq", nullable = false, updatable = false)
	private int stepSeq;

	/** Only unique within the reply. */
	@Column(name = "tool_call_id", nullable = false, updatable = false)
	private String toolCallId;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "tool_id", updatable = false)
	private McpTool tool;

	@Column(name = "tool_name", nullable = false, updatable = false, length = 320)
	private String toolName;

	@Column(name = "server_slug", nullable = false, updatable = false, length = 63)
	private String serverSlug;

	@Column(name = "definition_hash", nullable = false, updatable = false, length = 64)
	private String definitionHash;

	@Column(name = "destination_hash", nullable = false, updatable = false, length = 64)
	private String destinationHash;

	/** Of the original arguments, not of what is displayed. */
	@Column(name = "arguments_hash", nullable = false, updatable = false, length = 64)
	private String argumentsHash;

	/** Redacted and with invisible characters escaped. Null if content is not stored. */
	@Column(name = "arguments_display", updatable = false, columnDefinition = "text")
	private String argumentsDisplay;

	@Column(name = "arguments_redacted", nullable = false, updatable = false)
	private boolean argumentsRedacted;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private ApprovalStatus status = ApprovalStatus.PENDING;

	@Column(name = "requested_at", nullable = false, updatable = false)
	private Instant requestedAt;

	@Column(name = "expires_at", nullable = false, updatable = false)
	private Instant expiresAt;

	@Column(name = "decided_at")
	private Instant decidedAt;

	@Column(name = "decided_by", length = 32)
	private String decidedBy;

	/** Never given to a model. */
	@Column(name = "decision_reason", length = MAX_REASON_LENGTH)
	private String decisionReason;

	/** Set once, right before the call. */
	@Column(name = "executed_at")
	private Instant executedAt;

	public void decide(ApprovalStatus status, String decidedBy, String reason) {
		this.status = status;
		this.decidedBy = decidedBy;
		this.decisionReason = reason;
		this.decidedAt = Instant.now();
	}

}
