package com.ayushstwt.mcphub.constants;

import lombok.Getter;

import org.springframework.http.HttpStatus;

/** Error codes of the API. The constant name is the code sent to clients. */
@Getter
public enum ErrorMessages {

	E001(HttpStatus.NOT_FOUND, "Resource not found"),
	E002(HttpStatus.NOT_FOUND, "MCP server with id %s not found"),
	E003(HttpStatus.CONFLICT, "An MCP server with this name or slug already exists"),
	E004(HttpStatus.UNAUTHORIZED, "Authentication required"),
	E005(HttpStatus.BAD_REQUEST, "Validation failed"),
	E006(HttpStatus.BAD_REQUEST, "Malformed request"),
	E007(HttpStatus.BAD_REQUEST, "Server URL is not valid: the base URL must be http(s)://host[:port] with nothing "
			+ "after it, and the endpoint path must be a plain path starting with a single '/'"),
	E008(HttpStatus.BAD_REQUEST, "Server address is not allowed"),
	E009(HttpStatus.BAD_REQUEST, "MCP protocol %s is not supported yet"),
	E010(HttpStatus.FORBIDDEN, "Access denied"),
	E011(HttpStatus.CONFLICT, "The MCP server was changed by another request, please retry"),
	E012(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
	E013(HttpStatus.NOT_ACCEPTABLE, "Requested response type is not supported"),
	E014(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content type is not supported"),
	E015(HttpStatus.NOT_FOUND, "Agent with id %s not found"),
	E016(HttpStatus.CONFLICT, "An agent with this slug already exists"),
	E017(HttpStatus.NOT_FOUND, "Tool with id %s not found"),
	E018(HttpStatus.NOT_FOUND, "Run with id %s not found"),
	E019(HttpStatus.CONFLICT, "Some tools cannot be given to an agent, see errors"),
	E020(HttpStatus.CONFLICT, "The agent is disabled"),
	E021(HttpStatus.TOO_MANY_REQUESTS, "Too many runs at the same time, please retry later"),
	E022(HttpStatus.SERVICE_UNAVAILABLE, "The model provider is not available"),
	E023(HttpStatus.TOO_MANY_REQUESTS, "The model provider's rate limit was reached"),
	E024(HttpStatus.BAD_GATEWAY, "The model provider rejected the request or gave no usable reply"),
	E025(HttpStatus.BAD_GATEWAY, "An MCP server of the agent could not be used"),
	E026(HttpStatus.INTERNAL_SERVER_ERROR, "The run was interrupted before it finished"),
	E027(HttpStatus.NOT_FOUND, "Approval with id %s not found"),
	E028(HttpStatus.CONFLICT, "The approval was already decided or cancelled"),
	E029(HttpStatus.CONFLICT, "The approval expired"),
	E030(HttpStatus.TOO_MANY_REQUESTS, "Too many approvals are pending"),
	E031(HttpStatus.CONFLICT, "The run is not waiting for an approval"),
	E032(HttpStatus.INTERNAL_SERVER_ERROR, "The state of the paused run is too large or cannot be read"),
	E033(HttpStatus.SERVICE_UNAVAILABLE, "The numbers could not be calculated in time, please try a shorter date range"),
	E034(HttpStatus.SERVICE_UNAVAILABLE, "The retention preview could not be calculated in time, please retry later"),
	E035(HttpStatus.CONFLICT, "The tool's definition is not the one that was reviewed, please read the tool again"),
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");

	private final HttpStatus httpStatus;

	private final String message;

	ErrorMessages(HttpStatus httpStatus, String message) {
		this.httpStatus = httpStatus;
		this.message = message;
	}

	public String format(Object... args) {
		return String.format(message, args);
	}

}
