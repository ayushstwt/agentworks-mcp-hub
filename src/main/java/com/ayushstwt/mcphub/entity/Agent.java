package com.ayushstwt.mcphub.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

@Getter
@Setter
@Entity
@Table(name = "agent")
@SQLRestriction("is_deleted = false")
public class Agent extends BaseEntity {

	@Column(nullable = false, length = 120)
	private String name;

	@Column(nullable = false, length = 63)
	private String slug;

	@Column(length = 1000)
	private String description;

	@Column(name = "system_prompt", nullable = false, columnDefinition = "text")
	private String systemPrompt;

	/** Null for the configured default. */
	@Column(length = 200)
	private String model;

	/** Null for the configured default, which is also the upper bound. */
	@Column(name = "max_steps")
	private Integer maxSteps;

	@Column(nullable = false)
	private boolean enabled = true;

}
