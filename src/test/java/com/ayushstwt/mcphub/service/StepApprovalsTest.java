package com.ayushstwt.mcphub.service;

import java.util.Arrays;
import java.util.List;

import com.ayushstwt.mcphub.constants.ApprovalStatus;
import com.ayushstwt.mcphub.constants.RunStepType;
import com.ayushstwt.mcphub.entity.AgentRunStep;
import com.ayushstwt.mcphub.entity.ApprovalRequest;
import org.junit.jupiter.api.Test;

import static com.ayushstwt.mcphub.constants.RunStepType.APPROVAL_DECIDED;
import static com.ayushstwt.mcphub.constants.RunStepType.APPROVAL_REQUESTED;
import static com.ayushstwt.mcphub.constants.RunStepType.MODEL_CALL;
import static com.ayushstwt.mcphub.constants.RunStepType.TOOL_CALL;
import static org.assertj.core.api.Assertions.assertThat;

class StepApprovalsTest {

	@Test
	void theRequestOfASingleApprovalIsFound() {
		assertThat(match(List.of(approval(7, 1, "a.mail")), step(1, MODEL_CALL, null),
				step(2, APPROVAL_REQUESTED, "a.mail"), step(3, APPROVAL_DECIDED, "a.mail"),
				step(4, TOOL_CALL, "a.mail"), step(5, MODEL_CALL, null)))
			.containsExactly(null, 7L, null, null, null);
	}

	@Test
	void severalApprovalsOfOneReplyAreInTheOrderOfTheirIds() {
		assertThat(match(List.of(approval(7, 1, "a.mail"), approval(9, 1, "a.mail"), approval(12, 1, "a.pay")),
				step(1, MODEL_CALL, null), step(2, APPROVAL_REQUESTED, "a.mail"),
				step(3, APPROVAL_REQUESTED, "a.mail"), step(4, APPROVAL_REQUESTED, "a.pay"),
				// Decided in another order.
				step(5, APPROVAL_DECIDED, "a.pay"), step(6, APPROVAL_DECIDED, "a.mail"),
				step(7, APPROVAL_DECIDED, "a.mail")))
			.containsExactly(null, 7L, 9L, 12L, null, null, null);
	}

	@Test
	void everyPauseStartsAfterItsOwnModelCall() {
		assertThat(match(
				List.of(approval(7, 1, "a.mail"), approval(8, 1, "a.pay"), approval(20, 8, "a.pay"),
						approval(21, 8, "a.mail")),
				step(1, MODEL_CALL, null), step(2, APPROVAL_REQUESTED, "a.mail"),
				step(3, APPROVAL_REQUESTED, "a.pay"), step(4, APPROVAL_DECIDED, "a.mail"),
				step(5, APPROVAL_DECIDED, "a.pay"), step(6, TOOL_CALL, "a.mail"), step(7, TOOL_CALL, "a.pay"),
				step(8, MODEL_CALL, null), step(9, APPROVAL_REQUESTED, "a.pay"),
				step(10, APPROVAL_REQUESTED, "a.mail")))
			.containsExactly(null, 7L, 8L, null, null, null, null, null, 20L, 21L);
	}

	@Test
	void aCallThatTheHubRefusedHasOnlyItsDecision() {
		ApprovalRequest refused = approval(7, 1, "a.mail");
		refused.decide(ApprovalStatus.DENIED, ApprovalRequest.SYSTEM, "too long");

		assertThat(match(List.of(refused, approval(8, 1, "a.pay")), step(1, MODEL_CALL, null),
				step(2, APPROVAL_DECIDED, "a.mail"), step(3, APPROVAL_REQUESTED, "a.pay"),
				step(4, APPROVAL_DECIDED, "a.pay")))
			.containsExactly(null, 7L, 8L, null);
	}

	@Test
	void aRunWithoutApprovalsHasNone() {
		assertThat(match(List.of(), step(1, MODEL_CALL, null), step(2, TOOL_CALL, "a.add"),
				step(3, MODEL_CALL, null)))
			.containsOnlyNulls();
	}

	/** Not possible in the hub: the two requests are swapped, so counting alone would mix them up. */
	@Test
	void aBrokenOrderGivesNoIdInsteadOfAWrongOne() {
		assertThat(match(List.of(approval(7, 1, "a.mail"), approval(8, 1, "a.pay")), step(1, MODEL_CALL, null),
				step(2, APPROVAL_REQUESTED, "a.pay"), step(3, APPROVAL_REQUESTED, "a.mail")))
			.containsOnlyNulls();
	}

	/** Not possible in the hub, either: something else stands where the request should be. */
	@Test
	void aStepOfAnotherKindGetsNoId() {
		ApprovalRequest decided = approval(8, 5, "a.mail");
		decided.decide(ApprovalStatus.DENIED, ApprovalRequest.ADMIN, null);

		assertThat(match(List.of(approval(7, 1, "a.mail"), decided), step(1, MODEL_CALL, null),
				step(2, TOOL_CALL, "a.mail"), step(3, APPROVAL_REQUESTED, "a.mail"), step(5, MODEL_CALL, null),
				step(6, APPROVAL_DECIDED, "a.mail")))
			.containsOnlyNulls();
	}

	private static List<Long> match(List<ApprovalRequest> approvals, AgentRunStep... steps) {
		StepApprovals found = new StepApprovals(approvals);
		return Arrays.stream(steps).map(found::idFor).toList();
	}

	private static ApprovalRequest approval(long id, int modelCall, String tool) {
		ApprovalRequest approval = new ApprovalRequest();
		approval.setId(id);
		approval.setStepSeq(modelCall);
		approval.setToolName(tool);
		return approval;
	}

	private static AgentRunStep step(int seq, RunStepType type, String tool) {
		AgentRunStep step = new AgentRunStep();
		step.setSeq(seq);
		step.setType(type);
		step.setToolName(tool);
		return step;
	}

}
