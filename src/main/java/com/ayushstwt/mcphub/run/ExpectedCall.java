package com.ayushstwt.mcphub.run;

/** One tool call that is about to be executed. Its call id only counts together with the step of its reply. */
public record ExpectedCall(Long runId, Long agentId, int stepSeq, String callId, ApprovalBinding binding) {
}
