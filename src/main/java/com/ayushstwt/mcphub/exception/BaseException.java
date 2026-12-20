package com.ayushstwt.mcphub.exception;

import java.util.List;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.dto.ApiError;
import lombok.Getter;

/** The message is sent to clients, so it must never contain internals or secrets. */
@Getter
public abstract class BaseException extends RuntimeException {

	private final ErrorMessages errorMessage;

	/** Details per field or item, or null if there are none. */
	private final transient List<ApiError> errors;

	protected BaseException(ErrorMessages errorMessage, Object... args) {
		super(args == null || args.length == 0 ? errorMessage.getMessage() : errorMessage.format(args));
		this.errorMessage = errorMessage;
		this.errors = null;
	}

	protected BaseException(ErrorMessages errorMessage, List<ApiError> errors) {
		super(errorMessage.getMessage());
		this.errorMessage = errorMessage;
		this.errors = errors;
	}

}
