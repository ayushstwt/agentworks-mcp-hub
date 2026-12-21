package com.ayushstwt.mcphub.run;

import java.util.List;

import org.springframework.ai.chat.messages.Message;

/**
 * What a paused run needs to go on, apart from its counters.
 *
 * @param model null for the default
 * @param stepSeq the step of the reply whose calls are waiting
 * @param messages the whole conversation with the system prompt; ends with that reply
 * @param calls one per tool call of that reply, in the same order
 */
public record RunState(Long runId, String model, int maxSteps, int stepSeq, List<Message> messages,
		List<ReviewedCall> calls) {

	/** Leaves out all texts. */
	@Override
	public String toString() {
		return "RunState[runId=" + runId + "]";
	}

}
