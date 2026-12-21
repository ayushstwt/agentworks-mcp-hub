package com.ayushstwt.mcphub.entity;

import java.time.Instant;

import com.ayushstwt.mcphub.constants.RunStatus;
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
import org.hibernate.annotations.SQLRestriction;

/** Outlives its agent, so only the id of {@link #getAgent()} may be used. */
@Getter
@Setter
@Entity
@Table(name = "agent_run")
@SQLRestriction("is_deleted = false")
public class AgentRun extends BaseEntity {

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "agent_id", nullable = false, updatable = false)
	private Agent agent;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private RunStatus status = RunStatus.RUNNING;

	/** Redacted and cut. Null if content is not stored. */
	@Column(name = "input_message", columnDefinition = "text")
	private String inputMessage;

	/** Redacted and cut. Null if there is none or if content is not stored. */
	@Column(name = "final_answer", columnDefinition = "text")
	private String finalAnswer;

	@Column(name = "error_code", length = 32)
	private String errorCode;

	@Column(name = "prompt_tokens", nullable = false)
	private int promptTokens;

	@Column(name = "completion_tokens", nullable = false)
	private int completionTokens;

	/** Model calls so far. */
	@Column(name = "steps_used", nullable = false)
	private int stepsUsed;

	@Column(name = "tool_calls_used", nullable = false)
	private int toolCallsUsed;

	/** Without the time the run waited for approvals. Up to date when the run pauses or ends. */
	@Column(name = "active_ms", nullable = false)
	private long activeMs;

	/** When the run started or was last resumed. Null while it waits. */
	@Column(name = "running_since")
	private Instant runningSince;

	@Column(name = "started_at", nullable = false, updatable = false)
	private Instant startedAt;

	@Column(name = "finished_at")
	private Instant finishedAt;

}
