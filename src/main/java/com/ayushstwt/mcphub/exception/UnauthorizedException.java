package com.ayushstwt.mcphub.exception;

import com.ayushstwt.mcphub.constants.ErrorMessages;

/** The caller is not authenticated. */
public class UnauthorizedException extends BaseException {

	public UnauthorizedException(ErrorMessages errorMessage, Object... args) {
		super(errorMessage, args);
	}

}
