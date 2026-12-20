package com.ayushstwt.mcphub.exception;

import com.ayushstwt.mcphub.constants.ErrorMessages;

/** A requested resource does not exist. */
public class ResourceNotFoundException extends BaseException {

	public ResourceNotFoundException(ErrorMessages errorMessage, Object... args) {
		super(errorMessage, args);
	}

}
