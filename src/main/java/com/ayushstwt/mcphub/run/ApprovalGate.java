package com.ayushstwt.mcphub.run;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import com.ayushstwt.mcphub.service.ApprovalStore;
import com.ayushstwt.mcphub.service.ApprovalStore.Authorization;
import lombok.RequiredArgsConstructor;

import org.springframework.ai.model.tool.ToolCallDecision;
import org.springframework.ai.model.tool.ToolCallDecisions;

/**
 * Keeps one run from executing calls that are not allowed. It works in two layers, because Spring AI
 * executes whatever it gets an ALLOW decision for: {@link #enforce} replaces every ALLOW that the
 * database does not back up, and {@link #redeem} lets a tool only be called with a permit that the
 * first layer has issued.
 */
@RequiredArgsConstructor
public class ApprovalGate {

	static final String NO_PERMIT = "This action was denied: nothing allows it";

	private final ApprovalStore store;

	private final Long runId;

	private final Long agentId;

	private final List<Permit> permits = new ArrayList<>();

	/** Good for one call. Spring AI does not tell tools the id of the call, so it is found by its arguments. */
	private record Permit(ExpectedCall call, Long approvalId) {
	}

	/**
	 * Returns the decisions with every ALLOW turned into a DENY that is not justified, and forgets
	 * all earlier permits. Fails with E020 if the agent was disabled or deleted.
	 *
	 * @param stepSeq the step of the reply the calls are from
	 * @param offered the ids of the tools the model can call right now, by name
	 */
	public synchronized ToolCallDecisions enforce(int stepSeq, List<ReviewedCall> calls, ToolCallDecisions wanted,
			Map<String, Long> offered) {
		permits.clear();
		List<ToolCallDecision> decisions = new ArrayList<>();
		for (ReviewedCall call : calls) {
			ToolCallDecision decision = wanted.decisionOn(call.key());
			if (decision == null) {
				decision = ToolCallDecision.deny(call.key(), NO_PERMIT);
			}
			if (decision.allowed()) {
				String refusal = permit(stepSeq, call, offered.get(call.call().name()));
				if (refusal != null) {
					decision = ToolCallDecision.deny(call.key(), refusal);
				}
			}
			decisions.add(decision);
		}
		return new ToolCallDecisions(decisions);
	}

	/** Returns why the call must not be executed, or null. A permit is gone afterwards in any case. */
	public synchronized String redeem(Long toolId, String arguments) {
		String argumentsHash = ApprovalBinding.argumentsHash(arguments);
		for (Iterator<Permit> remaining = permits.iterator(); remaining.hasNext();) {
			Permit permit = remaining.next();
			ApprovalBinding binding = permit.call().binding();
			if (binding.toolId().equals(toolId) && binding.argumentsHash().equals(argumentsHash)) {
				remaining.remove();
				String refusal = permit.approvalId() == null ? null
						: store.consume(permit.call(), permit.approvalId());
				if (refusal != null) {
					store.revoke(permit.approvalId(), refusal);
				}
				return refusal;
			}
		}
		return NO_PERMIT;
	}

	private String permit(int stepSeq, ReviewedCall call, Long offeredToolId) {
		if (call.refusal() != null || call.binding() == null) {
			return call.refusal() == null ? NO_PERMIT : call.refusal();
		}
		// What was asked for may differ from what is saved, so the hash is made from the call itself.
		ApprovalBinding binding = new ApprovalBinding(call.binding().toolId(), call.binding().definitionHash(),
				call.binding().destinationHash(), ApprovalBinding.argumentsHash(call.call().arguments()));
		ExpectedCall expected = new ExpectedCall(runId, agentId, stepSeq, call.callId(), binding);
		Authorization authorization = store.authorize(expected);
		Long approvalId = authorization.approvalId();
		String refusal = authorization.refusal();
		if (refusal == null && !binding.toolId().equals(offeredToolId)) {
			refusal = ApprovalStore.TOOL_CHANGED;
		}
		if (refusal == null && call.needsApproval() && approvalId == null) {
			refusal = NO_PERMIT;
		}
		if (refusal == null) {
			permits.add(new Permit(expected, approvalId));
		}
		else if (approvalId != null) {
			store.revoke(approvalId, refusal);
		}
		return refusal;
	}

}
