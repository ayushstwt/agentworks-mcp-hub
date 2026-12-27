package com.ayushstwt.mcphub.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.ayushstwt.mcphub.constants.ApprovalStatus;
import com.ayushstwt.mcphub.constants.RunStepType;
import com.ayushstwt.mcphub.entity.AgentRunStep;
import com.ayushstwt.mcphub.entity.ApprovalRequest;

/**
 * Finds the approval that a step of the trace belongs to. Steps do not store it, but the approvals of
 * one reply are saved in the order of their ids, each with one step right after the model call. So
 * approval k of model call m belongs to step m + k. A step that does not fit its approval gets none,
 * because no approval is better than a wrong one.
 */
class StepApprovals {

	private final Map<Integer, ApprovalRequest> bySeq = new HashMap<>();

	/** @param approvals all approvals of one run, ordered by id */
	StepApprovals(List<ApprovalRequest> approvals) {
		Map<Integer, Integer> counts = new HashMap<>();
		for (ApprovalRequest approval : approvals) {
			int modelCall = approval.getStepSeq();
			bySeq.put(modelCall + counts.merge(modelCall, 1, Integer::sum), approval);
		}
	}

	/** Null if the step did not create an approval, or if it is not certain which one. */
	Long idFor(AgentRunStep step) {
		ApprovalRequest approval = bySeq.get(step.getSeq());
		return approval != null && approval.getToolName().equals(step.getToolName()) && fits(step.getType(), approval)
				? approval.getId() : null;
	}

	/** A first step that is already a decision is one of the hub, which did not ask anybody. */
	private static boolean fits(RunStepType type, ApprovalRequest approval) {
		return type == RunStepType.APPROVAL_REQUESTED
				|| (type == RunStepType.APPROVAL_DECIDED && approval.getStatus() == ApprovalStatus.DENIED
						&& ApprovalRequest.SYSTEM.equals(approval.getDecidedBy()));
	}

}
