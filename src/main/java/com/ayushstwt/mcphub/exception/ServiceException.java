package com.ayushstwt.mcphub.exception;

import com.ayushstwt.mcphub.constants.ErrorMessages;

/** A business rule was violated. */
public class ServiceException extends BaseException {

	public ServiceException(ErrorMessages errorMessage, Object... args) {
		super(errorMessage, args);
	}

}
