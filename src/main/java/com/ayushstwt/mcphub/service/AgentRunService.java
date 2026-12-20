package com.ayushstwt.mcphub.service;

import java.util.Objects;
import java.util.concurrent.Semaphore;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.dto.AgentRunRequest;
import com.ayushstwt.mcphub.dto.AgentRunResponse;
import com.ayushstwt.mcphub.entity.Agent;
import com.ayushstwt.mcphub.exception.AppException;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.run.AgentRunner;
import com.ayushstwt.mcphub.run.ModelClient;
import com.ayushstwt.mcphub.run.Redactor;
import com.ayushstwt.mcphub.run.RedactorFactory;
import com.ayushstwt.mcphub.run.RunPlan;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/** Starts runs and reads their traces. Not transactional on purpose: a run uses the network. */
@Slf4j
@Service
public class AgentRunService {

	private final AgentRunStore store;

	private final AgentRunner runner;

	private final ModelClient modelClient;

	private final RedactorFactory redactors;

	private final McpHubProperties.Runs limits;

	private final Semaphore slots;

	public AgentRunService(AgentRunStore store, AgentRunner runner, ModelClient modelClient,
			RedactorFactory redactors, McpHubProperties properties) {
		this.store = store;
		this.runner = runner;
		this.modelClient = modelClient;
		this.redactors = redactors;
		this.limits = properties.runs();
		this.slots = new Semaphore(limits.maxConcurrent());
	}

	/** Returns when the run is over. Problems before its start are thrown, later ones are part of the result. */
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
			slots.release();
			throw ex;
		}
		return runner.run(plan, slots::release);
	}

	public AgentRunResponse get(Long runId) {
		return store.get(runId);
	}

	public Page<AgentRunResponse> list(Long agentId, Pageable pageable) {
		return store.list(agentId, pageable);
	}

	/** Runs that a crash or a restart cut off would otherwise stay RUNNING forever. */
	@EventListener(ApplicationReadyEvent.class)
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
		return new RunPlan(runId, agent.getSystemPrompt(), agent.getModel(), maxSteps, message,
				store.getUsableTools(agent.getId()), redactor);
	}

}
