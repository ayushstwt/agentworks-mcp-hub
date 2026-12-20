package com.ayushstwt.mcphub.run;

/** The run has already ended, for example by its timeout, so its worker has to stop. */
class RunStoppedException extends RuntimeException {

	RunStoppedException() {
		super("The run has ended", null, false, false);
	}

}
