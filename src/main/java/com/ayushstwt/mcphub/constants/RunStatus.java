package com.ayushstwt.mcphub.constants;

/** MAX_STEPS_REACHED also covers the limit on tool calls. */
public enum RunStatus {

	RUNNING, COMPLETED, FAILED, TIMED_OUT, MAX_STEPS_REACHED

}
