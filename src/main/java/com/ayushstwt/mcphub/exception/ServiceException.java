package com.ayushstwt.mcphub.exception;

import java.util.List;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.dto.ApiError;

/** A business rule was violated. */
public class ServiceException extends BaseException {

	public ServiceException(ErrorMessages errorMessage, Object... args) {
		super(errorMessage, args);
	}

	private ServiceException(ErrorMessages errorMessage, List<ApiError> errors) {
		super(errorMessage, errors);
	}

	public static ServiceException withDetails(ErrorMessages errorMessage, List<ApiError> errors) {
		return new ServiceException(errorMessage, errors);
	}

}
