package com.ayushstwt.mcphub.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.constants.RunStatus;
import com.ayushstwt.mcphub.constants.RunStepType;
import com.ayushstwt.mcphub.constants.StepOutcome;
import com.ayushstwt.mcphub.dto.AgentRunResponse;
import com.ayushstwt.mcphub.dto.AgentRunStepResponse;
import com.ayushstwt.mcphub.entity.Agent;
import com.ayushstwt.mcphub.entity.AgentRun;
import com.ayushstwt.mcphub.entity.AgentRunStep;
import com.ayushstwt.mcphub.entity.McpTool;
import com.ayushstwt.mcphub.exception.ResourceNotFoundException;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.repository.AgentRepository;
import com.ayushstwt.mcphub.repository.AgentRunRepository;
import com.ayushstwt.mcphub.repository.AgentRunStepRepository;
import com.ayushstwt.mcphub.repository.McpToolRepository;
import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The short database transactions of runs. Nothing in here may use the network. */
@Component
@RequiredArgsConstructor
public class AgentRunStore {

	private final AgentRepository agents;

	private final McpToolRepository tools;

	private final AgentRunRepository runs;

	private final AgentRunStepRepository steps;

	/** A finished step, with its texts already redacted and cut. */
	public record NewStep(int seq, RunStepType type, Long toolId, String toolName, String arguments, String result,
			StepOutcome outcome, long durationMs) {
	}

	@Transactional(readOnly = true)
	public Agent getRunnableAgent(Long agentId) {
		Agent agent = getAgent(agentId);
		if (!agent.isEnabled()) {
			throw new ServiceException(ErrorMessages.E020);
		}
		return agent;
	}

	@Transactional(readOnly = true)
	public List<McpTool> getUsableTools(Long agentId) {
		return tools.findUsableByAgentId(agentId);
	}

	/** Returns the id of the new run. */
	@Transactional
	public Long create(Long agentId, String inputMessage) {
		AgentRun run = new AgentRun();
		run.setAgent(agents.getReferenceById(agentId));
		run.setInputMessage(inputMessage);
		run.setStartedAt(Instant.now());
		return runs.saveAndFlush(run).getId();
	}

	@Transactional
	public void addStep(Long runId, NewStep data) {
		AgentRunStep step = new AgentRunStep();
		step.setRun(runs.getReferenceById(runId));
		step.setSeq(data.seq());
		step.setType(data.type());
		step.setTool(data.toolId() == null ? null : tools.getReferenceById(data.toolId()));
		step.setToolName(data.toolName());
		step.setArguments(data.arguments());
		step.setResult(data.result());
		step.setOutcome(data.outcome());
		step.setDurationMs(data.durationMs());
		steps.saveAndFlush(step);
	}

	/** Returns the run with its steps, but without the texts of the steps. */
	@Transactional
	public AgentRunResponse finish(Long runId, RunStatus status, String finalAnswer, String errorCode,
			int promptTokens, int completionTokens) {
		AgentRun run = getRun(runId);
		run.setStatus(status);
		run.setFinalAnswer(finalAnswer);
		run.setErrorCode(errorCode);
		run.setPromptTokens(promptTokens);
		run.setCompletionTokens(completionTokens);
		run.setFinishedAt(Instant.now());
		runs.saveAndFlush(run);
		return AgentRunResponse.from(run,
				stepsOf(runId).stream().map(AgentRunStepResponse::withoutTexts).toList());
	}

	@Transactional(readOnly = true)
	public AgentRunResponse get(Long runId) {
		return AgentRunResponse.from(getRun(runId), stepsOf(runId));
	}

	@Transactional(readOnly = true)
	public Page<AgentRunResponse> list(Long agentId, Pageable pageable) {
		getAgent(agentId);
		return runs.findByAgentId(agentId, pageable).map(run -> AgentRunResponse.from(run, null));
	}

	/** Returns how many runs were still marked as running although they are older than that. */
	@Transactional
	public int failInterrupted(Duration age) {
		Instant now = Instant.now();
		return runs.failStale(now.minus(age), ErrorMessages.E026.name(), now);
	}

	private List<AgentRunStepResponse> stepsOf(Long runId) {
		return steps.findByRunIdOrderBySeq(runId).stream().map(AgentRunStepResponse::from).toList();
	}

	private Agent getAgent(Long id) {
		return agents.findById(id).orElseThrow(() -> new ResourceNotFoundException(ErrorMessages.E015, id));
	}

	private AgentRun getRun(Long id) {
		return runs.findById(id).orElseThrow(() -> new ResourceNotFoundException(ErrorMessages.E018, id));
	}

}
