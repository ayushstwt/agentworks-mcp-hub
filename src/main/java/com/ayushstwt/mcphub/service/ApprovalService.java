package com.ayushstwt.mcphub.service;

import java.util.stream.Collectors;

import com.ayushstwt.mcphub.constants.ApprovalStatus;
import com.ayushstwt.mcphub.dto.ApprovalDecisionRequest;
import com.ayushstwt.mcphub.dto.ApprovalResponse;
import com.ayushstwt.mcphub.entity.ApprovalRequest;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.run.ArgumentsDisplay;
import com.ayushstwt.mcphub.run.Redactor;
import com.ayushstwt.mcphub.run.RedactorFactory;
import com.ayushstwt.mcphub.run.RunState;
import com.ayushstwt.mcphub.run.RunStateCodec;
import com.ayushstwt.mcphub.service.ApprovalStore.Decided;
import com.ayushstwt.mcphub.service.ApprovalStore.Details;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/** The inbox of an approver. Not transactional on purpose: a run may only go on after the decision is saved. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApprovalService {

	private static final int MAX_MESSAGE_LENGTH = 500;

	private final ApprovalStore store;

	private final AgentRunService runService;

	private final RunStateCodec codec;

	private final RedactorFactory redactors;

	/** Both filters are optional. */
	public Page<ApprovalResponse> list(ApprovalStatus status, Long agentId, Pageable pageable) {
		return store.list(status, agentId, pageable);
	}

	/** If content is not stored, it comes from the encrypted state as long as the approval is pending. */
	public ApprovalResponse get(Long id) {
		Details details = store.getDetails(id);
		ApprovalResponse approval = details.approval();
		String arguments = approval.arguments();
		String message = details.inputMessage();
		if (arguments == null && approval.status() == ApprovalStatus.PENDING && details.encryptedState() != null) {
			RunState state = readable(details);
			if (state != null) {
				Redactor redactor = redactors.create();
				arguments = state.calls()
					.stream()
					.filter(call -> call.callId().equals(details.callId()))
					.findFirst()
					.map(call -> ArgumentsDisplay.of(call.call().arguments(), redactor).text())
					.orElse(null);
				message = state.messages()
					.stream()
					.filter(UserMessage.class::isInstance)
					.findFirst()
					.map(text -> redactor.redact(text.getText()))
					.orElse(null);
			}
		}
		return approval.withDetails(arguments, details.agentName(), message == null ? null : shorten(visible(message)),
				details.toolDescription() == null ? null : visible(details.toolDescription()));
	}

	/** Returns once the decision is saved. The run goes on in the background if nothing is left to decide. */
	public ApprovalResponse decide(Long id, ApprovalDecisionRequest request) {
		String reason = request.reason() == null || request.reason().isBlank() ? null
				: redactors.create().redact(request.reason(), ApprovalRequest.MAX_REASON_LENGTH);
		Decided decided = store.decide(id, request.decision(), reason);
		log.info("Approval {} of run {} was decided: {}", id, decided.approval().runId(),
				decided.approval().status());
		if (decided.allDecided()) {
			runService.resume(decided.approval().runId());
		}
		return decided.approval();
	}

	/** Fails the paused runs whose time is up and deletes states that nobody needs any more. */
	public void expireOverdue() {
		long expired = store.findExpired().stream().filter(store::expire).count();
		int deleted = store.deleteLeftoverStates();
		if (expired > 0 || deleted > 0) {
			log.info("{} paused runs expired, {} leftover states were deleted", expired, deleted);
		}
	}

	/** Null if the state cannot be read or belongs to a later pause of the run. */
	private RunState readable(Details details) {
		try {
			RunState state = codec.decode(details.approval().runId(), details.encryptedState());
			return state.stepSeq() == details.stepSeq() ? state : null;
		}
		catch (ServiceException ex) {
			log.warn("The state of run {} cannot be read", details.approval().runId());
			return null;
		}
	}

	private static String shorten(String text) {
		return text.length() <= MAX_MESSAGE_LENGTH ? text : text.substring(0, MAX_MESSAGE_LENGTH) + "...";
	}

	/** Line breaks are harmless in texts, unlike in arguments. */
	private static String visible(String text) {
		return text.lines().map(ArgumentsDisplay::escape).collect(Collectors.joining("\n"));
	}

}
