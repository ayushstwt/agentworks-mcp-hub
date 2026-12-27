package com.ayushstwt.mcphub.service;

import java.time.LocalDate;
import java.util.Objects;
import java.util.concurrent.Semaphore;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.constants.RunStatus;
import com.ayushstwt.mcphub.dto.AgentRunRequest;
import com.ayushstwt.mcphub.dto.AgentRunResponse;
import com.ayushstwt.mcphub.entity.Agent;
import com.ayushstwt.mcphub.exception.AppException;
import com.ayushstwt.mcphub.exception.BaseException;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.run.AgentRunner;
import com.ayushstwt.mcphub.run.ModelClient;
import com.ayushstwt.mcphub.run.Redactor;
import com.ayushstwt.mcphub.run.RedactorFactory;
import com.ayushstwt.mcphub.run.RunPlan;
import com.ayushstwt.mcphub.run.RunState;
import com.ayushstwt.mcphub.run.RunStateCodec;
import com.ayushstwt.mcphub.service.ApprovalStore.Claim;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/** Starts, resumes and cancels runs and reads their traces. Not transactional on purpose: a run uses the network. */
@Slf4j
@Service
public class AgentRunService {

	private final AgentRunStore store;

	private final ApprovalStore approvals;

	private final RunStateCodec codec;

	private final AgentRunner runner;

	private final ModelClient modelClient;

	private final RedactorFactory redactors;

	private final McpHubProperties.Runs limits;

	private final int maxRangeDays;

	private final Semaphore slots;

	public AgentRunService(AgentRunStore store, ApprovalStore approvals, RunStateCodec codec, AgentRunner runner,
			ModelClient modelClient, RedactorFactory redactors, McpHubProperties properties) {
		this.store = store;
		this.approvals = approvals;
		this.codec = codec;
		this.runner = runner;
		this.modelClient = modelClient;
		this.redactors = redactors;
		this.limits = properties.runs();
		this.maxRangeDays = properties.analytics().maxRangeDays();
		this.slots = new Semaphore(limits.maxConcurrent());
	}

	/** Returns when the run is over or waits for approvals. Problems before its start are thrown, later ones are part of the result. */
	public AgentRunResponse run(Long agentId, AgentRunRequest request) {
		Agent agent = store.getRunnableAgent(agentId);
		if (request.message().length() > limits.maxMessageChars()) {
			throw AppException.invalidField("message", "must be at most " + limits.maxMessageChars() + " characters");
		}
		modelClient.checkAvailable(agent.getModel());
		if (!slots.tryAcquire()) {
			throw new ServiceException(ErrorMessages.E021);
		}
		RunPlan plan;
		try {
			plan = start(agent, request.message());
		}
		catch (RuntimeException ex) {
			releaseSlot();
			throw ex;
		}
		return runner.run(plan, this::releaseSlot);
	}

	/**
	 * Goes on with a paused run in the background, if all its approvals are decided. Does nothing if
	 * no slot is free: the run stays in the database and is tried again when a run ends and by
	 * every sweep.
	 */
	public void resume(Long runId) {
		Thread.ofVirtual().name("agent-resume-" + runId).start(() -> {
			try {
				resumeNow(runId);
			}
			catch (RuntimeException ex) {
				log.error("Run {} could not be resumed: {}", runId, ex.getClass().getName());
			}
		});
	}

	/** Tries the paused runs that have nothing left to decide. */
	public void resumeReady() {
		approvals.findReadyToResume(limits.maxConcurrent()).forEach(this::resume);
	}

	public AgentRunResponse cancel(Long runId) {
		return approvals.cancel(runId);
	}

	public AgentRunResponse get(Long runId) {
		return store.get(runId);
	}

	public Page<AgentRunResponse> list(Long agentId, Pageable pageable) {
		return store.list(agentId, pageable);
	}

	/**
	 * The runs of all agents. Every filter can be null.
	 *
	 * @param from first UTC day on which a run started, together with {@code to}
	 * @param to last UTC day, included
	 */
	public Page<AgentRunResponse> search(RunStatus status, Long agentId, LocalDate from, LocalDate to,
			Pageable pageable) {
		DateRange range = from == null && to == null ? null : DateRange.checked(from, to, maxRangeDays);
		return store.search(status, agentId, range, pageable);
	}

	/** Runs that a crash or a restart cut off would otherwise stay RUNNING forever. */
	public void failInterruptedRuns() {
		int count = store.failInterrupted(limits.staleAfter());
		if (count > 0) {
			log.info("{} interrupted runs were marked as failed", count);
		}
	}

	private RunPlan start(Agent agent, String message) {
		Redactor redactor = redactors.create();
		int maxSteps = Math.min(Objects.requireNonNullElse(agent.getMaxSteps(), limits.maxSteps()), limits.maxSteps());
		Long runId = store.create(agent.getId(), limits.storeContent() ? redactor.redact(message) : null);
		return RunPlan.start(runId, agent.getId(), agent.getSystemPrompt(), agent.getModel(), maxSteps, message,
				store.getUsableTools(agent.getId()), redactor);
	}

	private void resumeNow(Long runId) {
		if (!slots.tryAcquire()) {
			return;
		}
		RunPlan plan;
		try {
			plan = approvals.claim(runId).map(claim -> planOf(runId, claim)).orElse(null);
		}
		catch (RuntimeException ex) {
			releaseSlot();
			throw ex;
		}
		if (plan == null) {
			releaseSlot();
			return;
		}
		log.info("Run {} goes on", runId);
		runner.run(plan, this::releaseSlot);
	}

	/** From here on the run is RUNNING, so it has to end properly if this fails. Returns null in that case. */
	private RunPlan planOf(Long runId, Claim claim) {
		try {
			RunState state = codec.decode(runId, claim.encryptedState());
			return new RunPlan(runId, claim.agentId(), state, store.getUsableTools(claim.agentId()),
					redactors.create(), claim.progress(), claim.lastSeq());
		}
		catch (RuntimeException ex) {
			ErrorMessages error = ex instanceof BaseException known ? known.getErrorMessage()
					: ErrorMessages.INTERNAL_ERROR;
			log.warn("Run {} cannot go on: {}", runId, error.name());
			store.finish(runId, RunStatus.FAILED, null, error.name(), claim.progress());
			return null;
		}
	}

	/** Runs that wait for a slot do not notice by themselves that one is free. */
	private void releaseSlot() {
		slots.release();
		try {
			resumeReady();
		}
		catch (RuntimeException ex) {
			// The next sweep tries again.
			log.warn("Waiting runs could not be looked up: {}", ex.getClass().getName());
		}
	}

}
