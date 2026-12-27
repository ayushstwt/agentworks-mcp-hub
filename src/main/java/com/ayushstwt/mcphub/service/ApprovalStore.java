package com.ayushstwt.mcphub.service;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ApprovalDecision;
import com.ayushstwt.mcphub.constants.ApprovalStatus;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.constants.RunStatus;
import com.ayushstwt.mcphub.constants.RunStepType;
import com.ayushstwt.mcphub.constants.StepOutcome;
import com.ayushstwt.mcphub.constants.ToolRiskLevel;
import com.ayushstwt.mcphub.dto.AgentRunResponse;
import com.ayushstwt.mcphub.dto.ApprovalResponse;
import com.ayushstwt.mcphub.entity.Agent;
import com.ayushstwt.mcphub.entity.AgentRun;
import com.ayushstwt.mcphub.entity.AgentRunState;
import com.ayushstwt.mcphub.entity.ApprovalRequest;
import com.ayushstwt.mcphub.entity.McpTool;
import com.ayushstwt.mcphub.exception.ResourceNotFoundException;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.repository.AgentRepository;
import com.ayushstwt.mcphub.repository.AgentRunRepository;
import com.ayushstwt.mcphub.repository.AgentRunStateRepository;
import com.ayushstwt.mcphub.repository.AgentRunStepRepository;
import com.ayushstwt.mcphub.repository.ApprovalRequestRepository;
import com.ayushstwt.mcphub.repository.McpToolRepository;
import com.ayushstwt.mcphub.run.ApprovalBinding;
import com.ayushstwt.mcphub.run.ExpectedCall;
import com.ayushstwt.mcphub.run.RunProgress;
import com.ayushstwt.mcphub.run.RunStateCodec;
import com.ayushstwt.mcphub.service.AgentRunStore.NewStep;
import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The short database transactions of approvals and paused runs. Whatever changes a paused run locks
 * the run first, so a decision, a resume, a cancellation and the expiry can never overlap.
 */
@Component
@RequiredArgsConstructor
public class ApprovalStore {

	public static final String USER_DENIED = "The user denied this action.";

	static final String NOT_APPROVED = "This action was denied: it was not approved";

	public static final String TOOL_CHANGED = "This action was denied: the tool was changed or is not available any more";

	static final String ARGUMENTS_CHANGED = "This action was denied: its arguments are not the approved ones";

	static final String ALREADY_USED = "This action was denied: its approval was already used";

	private final AgentRepository agents;

	private final McpToolRepository tools;

	private final AgentRunRepository runs;

	private final AgentRunStepRepository steps;

	private final ApprovalRequestRepository approvals;

	private final AgentRunStateRepository states;

	private final AgentRunStore runStore;

	private final McpHubProperties properties;

	/**
	 * @param argumentsDisplay null if content is not stored
	 * @param refusal why the hub denies the call without asking, or null
	 */
	public record NewApproval(String callId, ApprovalBinding binding, String toolName, String serverSlug,
			String argumentsDisplay, boolean argumentsRedacted, String refusal) {
	}

	/** @param refusal null if the call may be executed */
	public record Authorization(Long approvalId, String refusal) {
	}

	/** A paused run that is running again. Its state is already deleted from the database. */
	public record Claim(Long agentId, String encryptedState, RunProgress progress, int lastSeq) {
	}

	/** @param allDecided whether the run can go on */
	public record Decided(ApprovalResponse approval, boolean allDecided) {
	}

	/** @param encryptedState null if the run is not paused any more */
	public record Details(ApprovalResponse approval, int stepSeq, String callId, String agentName,
			String inputMessage, String toolDescription, String encryptedState) {
	}

	// Pausing and going on

	/** Saves the approvals and the state and pauses the run, or fails with E030 if too many are pending. */
	@Transactional
	public AgentRunResponse pause(Long runId, int stepSeq, List<NewApproval> requested, String encryptedState,
			RunProgress progress, int lastSeq) {
		approvals.lockCounting();
		AgentRun run = lockRun(runId);
		if (run.getStatus() != RunStatus.RUNNING) {
			return runStore.toResponse(run);
		}
		long added = requested.stream().filter(approval -> approval.refusal() == null).count();
		McpHubProperties.Approvals limits = properties.approvals();
		if (approvals.countByStatus(ApprovalStatus.PENDING) + added > limits.maxPending() || approvals
			.countPendingByAgentId(run.getAgent().getId()) + added > limits.maxPendingPerAgent()) {
			throw new ServiceException(ErrorMessages.E030);
		}
		Instant now = Instant.now();
		Instant expiresAt = now.plus(limits.expiry());
		add(run, stepSeq, requested, now, expiresAt, lastSeq);
		AgentRunState state = new AgentRunState();
		state.setRun(run);
		state.setStateEncrypted(encryptedState);
		state.setFormatVersion(RunStateCodec.FORMAT);
		state.setCreatedAt(now);
		state.setExpiresAt(expiresAt);
		states.save(state);
		progress.applyTo(run);
		run.setStatus(RunStatus.AWAITING_APPROVAL);
		run.setRunningSince(null);
		runs.saveAndFlush(run);
		return runStore.toResponse(run);
	}

	/** Records calls that are denied without asking. Returns the last step. */
	@Transactional
	public int addRefused(Long runId, int stepSeq, List<NewApproval> refused, int lastSeq) {
		Instant now = Instant.now();
		return add(runs.getReferenceById(runId), stepSeq, refused, now, now, lastSeq);
	}

	/**
	 * Takes a paused run whose approvals are all decided. The status changes and the state is deleted
	 * in the same transaction, so this works only once per pause. Empty if there is nothing to take.
	 */
	@Transactional
	public Optional<Claim> claim(Long runId) {
		AgentRun run = lockRun(runId);
		AgentRunState state = states.findByRunId(runId).orElse(null);
		Instant now = Instant.now();
		if (run.getStatus() != RunStatus.AWAITING_APPROVAL || state == null || !state.getExpiresAt().isAfter(now)
				|| !approvals.findByRunIdAndStatusOrderById(runId, ApprovalStatus.PENDING).isEmpty()) {
			return Optional.empty();
		}
		Claim claim = new Claim(run.getAgent().getId(), state.getStateEncrypted(), RunProgress.of(run),
				steps.findLastSeq(runId));
		run.setStatus(RunStatus.RUNNING);
		run.setRunningSince(now);
		runs.saveAndFlush(run);
		states.deleteByRunId(runId);
		return Optional.of(claim);
	}

	@Transactional(readOnly = true)
	public List<Long> findReadyToResume(int limit) {
		return runs.findReadyToResume(Instant.now(), Limit.of(limit));
	}

	// Deciding

	/** Fails with E028 if it is decided already, and with E029 if it is too late, which also ends the run. */
	@Transactional(noRollbackFor = ServiceException.class)
	public Decided decide(Long id, ApprovalDecision decision, String reason) {
		Long runId = approvals.findRunId(id)
			.orElseThrow(() -> new ResourceNotFoundException(ErrorMessages.E027, id));
		// The approval is only read after this, so it is what the request before has left.
		AgentRun run = lockRun(runId);
		ApprovalRequest approval = approvals.findById(id).orElseThrow();
		if (approval.getStatus() == ApprovalStatus.EXPIRED) {
			throw new ServiceException(ErrorMessages.E029);
		}
		if (approval.getStatus() != ApprovalStatus.PENDING || run.getStatus() != RunStatus.AWAITING_APPROVAL) {
			throw new ServiceException(ErrorMessages.E028);
		}
		Instant now = Instant.now();
		if (!approval.getExpiresAt().isAfter(now)) {
			end(run, RunStatus.FAILED, ErrorMessages.E029, ApprovalStatus.EXPIRED, ApprovalRequest.SYSTEM);
			throw new ServiceException(ErrorMessages.E029);
		}
		close(approval, decision == ApprovalDecision.APPROVE ? ApprovalStatus.APPROVED : ApprovalStatus.DENIED,
				ApprovalRequest.ADMIN, reason, steps.findLastSeq(runId) + 1);
		approvals.saveAndFlush(approval);
		boolean allDecided = approvals.findByRunIdAndStatusOrderById(runId, ApprovalStatus.PENDING).isEmpty();
		if (allDecided) {
			states.findByRunId(runId)
				.ifPresent(state -> state.setExpiresAt(now.plus(properties.approvals().expiry())));
		}
		return new Decided(ApprovalResponse.from(approval), allDecided);
	}

	/** Only for a paused run, otherwise E031. */
	@Transactional
	public AgentRunResponse cancel(Long runId) {
		AgentRun run = lockRun(runId);
		if (run.getStatus() != RunStatus.AWAITING_APPROVAL) {
			throw new ServiceException(ErrorMessages.E031);
		}
		end(run, RunStatus.CANCELLED, null, ApprovalStatus.CANCELLED, ApprovalRequest.ADMIN);
		return runStore.toResponse(run);
	}

	@Transactional(readOnly = true)
	public List<Long> findExpired() {
		return runs.findExpired(Instant.now());
	}

	/** Fails the run if it is still paused and its time is up. */
	@Transactional
	public boolean expire(Long runId) {
		AgentRun run = lockRun(runId);
		AgentRunState state = states.findByRunId(runId).orElse(null);
		if (run.getStatus() != RunStatus.AWAITING_APPROVAL
				|| (state != null && state.getExpiresAt().isAfter(Instant.now()))) {
			return false;
		}
		if (state == null) {
			end(run, RunStatus.FAILED, ErrorMessages.E032, ApprovalStatus.CANCELLED, ApprovalRequest.SYSTEM);
		}
		else {
			end(run, RunStatus.FAILED, ErrorMessages.E029, ApprovalStatus.EXPIRED, ApprovalRequest.SYSTEM);
		}
		return true;
	}

	@Transactional
	public int deleteLeftoverStates() {
		return states.deleteLeftovers();
	}

	// Executing

	/** Fails with E020 if the agent was disabled or deleted. */
	@Transactional(readOnly = true)
	public void checkEnabled(Long agentId) {
		if (!agents.findById(agentId).map(Agent::isEnabled).orElse(false)) {
			throw new ServiceException(ErrorMessages.E020);
		}
	}

	/**
	 * Checks against the database whether the call may be executed right now: the tool must still be
	 * the agent's and unchanged, and there must be a fitting approval unless the tool is SAFE and
	 * nobody was asked. Fails with E020 if the agent was disabled or deleted.
	 */
	@Transactional(readOnly = true)
	public Authorization authorize(ExpectedCall call) {
		return check(call);
	}

	/** Uses up the approval, which works only once. Returns why the call may not be executed, or null. */
	@Transactional
	public String consume(ExpectedCall call, Long approvalId) {
		// Nobody can reclassify, detach or change the tool until this is over.
		tools.lockByIds(List.of(call.binding().toolId()));
		Authorization current = check(call);
		if (current.refusal() != null) {
			return current.refusal();
		}
		if (!approvalId.equals(current.approvalId())) {
			return NOT_APPROVED;
		}
		return approvals.markExecuted(approvalId, Instant.now()) == 1 ? null : ALREADY_USED;
	}

	/** Turns an approval that was not used into a denial. */
	@Transactional
	public void revoke(Long approvalId, String reason) {
		approvals.findById(approvalId)
			.filter(approval -> approval.getStatus() == ApprovalStatus.APPROVED && approval.getExecutedAt() == null)
			.ifPresent(approval -> approval.decide(ApprovalStatus.DENIED, ApprovalRequest.SYSTEM, reason));
	}

	@Transactional
	public void revokeAll(Long runId, String reason) {
		approvals.findByRunIdAndStatusOrderById(runId, ApprovalStatus.APPROVED)
			.forEach(approval -> revoke(approval.getId(), reason));
	}

	// Reading

	/** Both filters are optional. */
	@Transactional(readOnly = true)
	public Page<ApprovalResponse> list(ApprovalStatus status, Long agentId, Pageable pageable) {
		Set<ApprovalStatus> statuses = status == null ? EnumSet.allOf(ApprovalStatus.class) : EnumSet.of(status);
		Page<ApprovalResponse> page = approvals.search(statuses, agentId, pageable).map(ApprovalResponse::from);
		Map<Long, String> names = agents
			.findNamesEvenIfDeleted(page.stream().map(ApprovalResponse::agentId).collect(Collectors.toSet()));
		return page.map(approval -> approval.withAgentName(names.get(approval.agentId())));
	}

	@Transactional(readOnly = true)
	public Details getDetails(Long id) {
		ApprovalRequest approval = approvals.findById(id)
			.orElseThrow(() -> new ResourceNotFoundException(ErrorMessages.E027, id));
		AgentRun run = approval.getRun();
		Long toolId = approval.getTool() == null ? null : approval.getTool().getId();
		String description = toolId == null ? null
				: tools.findById(toolId).map(McpTool::getDescription).orElse(null);
		return new Details(ApprovalResponse.from(approval), approval.getStepSeq(), approval.getToolCallId(),
				agents.findNameEvenIfDeleted(run.getAgent().getId()), run.getInputMessage(), description,
				states.findByRunId(run.getId()).map(AgentRunState::getStateEncrypted).orElse(null));
	}

	private Authorization check(ExpectedCall call) {
		checkEnabled(call.agentId());
		ApprovalBinding binding = call.binding();
		ApprovalRequest approval = approvals
			.findByRunIdAndStepSeqAndToolCallId(call.runId(), call.stepSeq(), call.callId())
			.orElse(null);
		Long approvalId = approval == null ? null : approval.getId();
		if (approval != null && approval.getStatus() != ApprovalStatus.APPROVED) {
			boolean byUser = approval.getStatus() == ApprovalStatus.DENIED
					&& ApprovalRequest.ADMIN.equals(approval.getDecidedBy());
			return new Authorization(approvalId, byUser ? USER_DENIED : NOT_APPROVED);
		}
		McpTool tool = tools.findUsable(call.agentId(), binding.toolId()).orElse(null);
		if (tool == null || !binding.fits(tool)) {
			return new Authorization(approvalId, TOOL_CHANGED);
		}
		if (approval == null) {
			return new Authorization(null, tool.getRiskLevel() == ToolRiskLevel.SAFE ? null : NOT_APPROVED);
		}
		if (approval.getExecutedAt() != null) {
			return new Authorization(approvalId, ALREADY_USED);
		}
		if (approval.getTool() == null || !binding.toolId().equals(approval.getTool().getId())
				|| !approval.getDefinitionHash().equals(binding.definitionHash())
				|| !approval.getDestinationHash().equals(binding.destinationHash())) {
			return new Authorization(approvalId, TOOL_CHANGED);
		}
		return new Authorization(approvalId,
				approval.getArgumentsHash().equals(binding.argumentsHash()) ? null : ARGUMENTS_CHANGED);
	}

	private int add(AgentRun run, int stepSeq, List<NewApproval> requested, Instant now, Instant expiresAt,
			int lastSeq) {
		int seq = lastSeq;
		for (NewApproval data : requested) {
			ApprovalRequest approval = new ApprovalRequest();
			approval.setRun(run);
			approval.setStepSeq(stepSeq);
			approval.setToolCallId(data.callId());
			approval.setTool(tools.getReferenceById(data.binding().toolId()));
			approval.setToolName(data.toolName());
			approval.setServerSlug(data.serverSlug());
			approval.setDefinitionHash(data.binding().definitionHash());
			approval.setDestinationHash(data.binding().destinationHash());
			approval.setArgumentsHash(data.binding().argumentsHash());
			approval.setArgumentsDisplay(data.argumentsDisplay());
			approval.setArgumentsRedacted(data.argumentsRedacted());
			approval.setRequestedAt(now);
			approval.setExpiresAt(expiresAt);
			approvals.save(approval);
			if (data.refusal() == null) {
				addStep(approval, ++seq, RunStepType.APPROVAL_REQUESTED, StepOutcome.PENDING, "Waits for a decision",
						Duration.ZERO);
			}
			else {
				close(approval, ApprovalStatus.DENIED, ApprovalRequest.SYSTEM, data.refusal(), ++seq);
			}
		}
		return seq;
	}

	/** Ends a paused run together with everything that is still pending. */
	private void end(AgentRun run, RunStatus status, ErrorMessages error, ApprovalStatus pending, String decidedBy) {
		int seq = steps.findLastSeq(run.getId());
		for (ApprovalRequest approval : approvals.findByRunIdAndStatusOrderById(run.getId(),
				ApprovalStatus.PENDING)) {
			close(approval, pending, decidedBy, null, ++seq);
		}
		run.setStatus(status);
		run.setErrorCode(error == null ? null : error.name());
		run.setFinishedAt(Instant.now());
		runs.saveAndFlush(run);
		states.deleteByRunId(run.getId());
	}

	/** Also leaves a step in the trace, whose duration is the time the decision took. */
	private void close(ApprovalRequest approval, ApprovalStatus status, String decidedBy, String reason, int seq) {
		approval.decide(status, decidedBy, reason);
		StepOutcome outcome = switch (status) {
			case APPROVED -> StepOutcome.APPROVED;
			case DENIED -> StepOutcome.DENIED;
			case EXPIRED -> StepOutcome.EXPIRED;
			case CANCELLED -> StepOutcome.CANCELLED;
			case PENDING -> throw new IllegalArgumentException("Not a decision");
		};
		addStep(approval, seq, RunStepType.APPROVAL_DECIDED, outcome, "Decided by " + decidedBy,
				Duration.between(approval.getRequestedAt(), approval.getDecidedAt()));
	}

	private void addStep(ApprovalRequest approval, int seq, RunStepType type, StepOutcome outcome, String note,
			Duration duration) {
		runStore.addStep(approval.getRun().getId(), new NewStep(seq, type, approval.getTool().getId(),
				approval.getToolName(), null, note, outcome, duration.toMillis()));
	}

	private AgentRun lockRun(Long runId) {
		return runs.lockById(runId).orElseThrow(() -> new ResourceNotFoundException(ErrorMessages.E018, runId));
	}

}
