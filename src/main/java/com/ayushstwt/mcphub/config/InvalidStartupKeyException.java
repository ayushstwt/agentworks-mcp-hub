package com.ayushstwt.mcphub.config;

import lombok.Getter;

/** A required key is missing or not usable. Never carries the key itself. */
@Getter
public class InvalidStartupKeyException extends RuntimeException {

	private final String action;

	public InvalidStartupKeyException(String message, String action) {
		super(message);
		this.action = action;
	}

}
