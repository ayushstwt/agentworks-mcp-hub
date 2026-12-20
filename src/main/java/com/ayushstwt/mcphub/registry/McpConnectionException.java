package com.ayushstwt.mcphub.registry;

import com.ayushstwt.mcphub.registry.DiscoveryResult.Problem;
import lombok.Getter;

/** A server could not be used. Has no cause, because that could contain text from the server. */
@Getter
public class McpConnectionException extends RuntimeException {

	private final Problem problem;

	public McpConnectionException(Problem problem) {
		super(problem.getMessage());
		this.problem = problem;
	}

}
