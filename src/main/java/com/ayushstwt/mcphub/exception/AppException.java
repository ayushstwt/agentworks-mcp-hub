package com.ayushstwt.mcphub.exception;

import java.util.List;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.dto.ApiError;

/** Any other application error. */
public class AppException extends BaseException {

	public AppException(ErrorMessages errorMessage, Object... args) {
		super(errorMessage, args);
	}

	private AppException(List<ApiError> errors) {
		super(ErrorMessages.E005, errors);
	}

	/** A validation error on one request field. */
	public static AppException invalidField(String field, String message) {
		return new AppException(List.of(new ApiError(field, message)));
	}

}
