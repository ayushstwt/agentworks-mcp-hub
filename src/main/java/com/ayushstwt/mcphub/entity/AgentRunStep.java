package com.ayushstwt.mcphub.entity;

import com.ayushstwt.mcphub.constants.RunStepType;
import com.ayushstwt.mcphub.constants.StepOutcome;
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

/** One model call, tool call or approval event of a run. Outlives the tool, so only the id of {@link #getTool()} may be used. */
@Getter
@Setter
@Entity
@Table(name = "agent_run_step")
@SQLRestriction("is_deleted = false")
public class AgentRunStep extends BaseEntity {

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "run_id", nullable = false, updatable = false)
	private AgentRun run;

	@Column(nullable = false, updatable = false)
	private int seq;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private RunStepType type;

	/** Null for model calls and for names that are not a tool of the agent. */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "tool_id", updatable = false)
	private McpTool tool;

	@Column(name = "tool_name", length = 320)
	private String toolName;

	@Column(columnDefinition = "text")
	private String arguments;

	/** The tool's result, the visible text of the model, or a fixed note of the hub. */
	@Column(columnDefinition = "text")
	private String result;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private StepOutcome outcome;

	@Column(name = "duration_ms", nullable = false)
	private long durationMs;

}
