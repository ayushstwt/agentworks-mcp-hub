package com.ayushstwt.mcphub.exception;

import com.ayushstwt.mcphub.constants.ErrorMessages;

/** A resource with the same unique value exists. */
public class ResourceAlreadyExistException extends BaseException {

	public ResourceAlreadyExistException(ErrorMessages errorMessage, Object... args) {
		super(errorMessage, args);
	}

}
