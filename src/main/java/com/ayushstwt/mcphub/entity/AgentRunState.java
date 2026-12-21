package com.ayushstwt.mcphub.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

/** The encrypted conversation of a paused run. The row is really deleted when the run goes on or ends. */
@Getter
@Setter
@Entity
@Table(name = "agent_run_state")
@SQLRestriction("is_deleted = false")
public class AgentRunState extends BaseEntity {

	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "run_id", nullable = false, updatable = false)
	private AgentRun run;

	@Column(name = "state_encrypted", nullable = false, updatable = false, columnDefinition = "text")
	private String stateEncrypted;

	@Column(name = "format_version", nullable = false, updatable = false)
	private int formatVersion;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** First the end of the time to decide, then of the time to find a free slot. */
	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

}
