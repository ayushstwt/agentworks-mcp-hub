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
