package com.ayushstwt.mcphub.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

/** A tool that an agent may use. Detaching the tool really deletes the row. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "agent_tool")
@SQLRestriction("is_deleted = false")
public class AgentTool extends BaseEntity {

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "agent_id", nullable = false, updatable = false)
	private Agent agent;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "tool_id", nullable = false, updatable = false)
	private McpTool tool;

	public AgentTool(Agent agent, McpTool tool) {
		this.agent = agent;
		this.tool = tool;
	}

}
