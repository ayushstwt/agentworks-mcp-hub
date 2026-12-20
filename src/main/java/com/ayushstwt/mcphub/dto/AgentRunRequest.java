package com.ayushstwt.mcphub.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/** The length limit is configurable, so the service checks it. */
public record AgentRunRequest(@Schema(example = "What is 17 plus 25?") @NotBlank String message) {

	/** Leaves out the message. */
	@Override
	public String toString() {
		return "AgentRunRequest[]";
	}

}
