package com.ayushstwt.mcphub.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.dto.AgentRequest;
import com.ayushstwt.mcphub.dto.AgentResponse;
import com.ayushstwt.mcphub.dto.ApiError;
import com.ayushstwt.mcphub.entity.Agent;
import com.ayushstwt.mcphub.entity.AgentTool;
import com.ayushstwt.mcphub.entity.McpTool;
import com.ayushstwt.mcphub.exception.AppException;
import com.ayushstwt.mcphub.exception.ResourceAlreadyExistException;
import com.ayushstwt.mcphub.exception.ResourceNotFoundException;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.repository.AgentRepository;
import com.ayushstwt.mcphub.repository.AgentToolRepository;
import com.ayushstwt.mcphub.repository.McpToolRepository;
import lombok.RequiredArgsConstructor;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Manages the agents and the tools they may use. */
@Service
@RequiredArgsConstructor
public class AgentService {

	private static final long NO_ID = -1;

	private final AgentRepository agents;

	private final AgentToolRepository agentTools;

	private final McpToolRepository tools;

	private final McpHubProperties properties;

	@Transactional
	public AgentResponse create(AgentRequest request) {
		return save(new Agent(), request);
	}

	@Transactional(readOnly = true)
	public AgentResponse get(Long id) {
		return toResponse(
				agents.findById(id).orElseThrow(() -> new ResourceNotFoundException(ErrorMessages.E015, id)));
	}

	@Transactional(readOnly = true)
	public Page<AgentResponse> list(Pageable pageable) {
		Page<Agent> page = agents.findAll(pageable);
		Map<Long, List<McpTool>> attached = agentTools.findByAgentIds(page.map(Agent::getId).getContent())
			.stream()
			.collect(Collectors.groupingBy(entry -> entry.getAgent().getId(),
					Collectors.mapping(AgentTool::getTool, Collectors.toList())));
		return page.map(agent -> AgentResponse.from(agent, attached.getOrDefault(agent.getId(), List.of())));
	}

	@Transactional
	public AgentResponse update(Long id, AgentRequest request) {
		return save(lock(id), request);
	}

	/** The runs of the agent are kept. */
	@Transactional
	public void delete(Long id) {
		Agent agent = lock(id);
		agent.setDeleted(true);
		agents.saveAndFlush(agent);
		agentTools.deleteByAgentId(id);
	}

	/** All or nothing: one tool that cannot be used rejects the whole list. */
	@Transactional
	public AgentResponse replaceTools(Long id, List<Long> toolIds) {
		Agent agent = lock(id);
		Set<Long> wanted = new LinkedHashSet<>(toolIds);
		// Locked, so that no tool can lose its classification before the new list is saved.
		Map<Long, McpTool> found = tools.lockByIds(wanted)
			.stream()
			.collect(Collectors.toMap(McpTool::getId, Function.identity()));
		List<ApiError> problems = new ArrayList<>();
		for (Long toolId : wanted) {
			String problem = problemWith(found.get(toolId));
			if (problem != null) {
				problems.add(new ApiError(toolId.toString(), problem));
			}
		}
		if (!problems.isEmpty()) {
			throw ServiceException.withDetails(ErrorMessages.E019, problems);
		}
		agentTools.deleteByAgentId(id);
		agentTools.saveAllAndFlush(found.values().stream().map(tool -> new AgentTool(agent, tool)).toList());
		return toResponse(agent);
	}

	private static String problemWith(McpTool tool) {
		if (tool == null) {
			return "does not exist";
		}
		if (tool.getRemovedAt() != null) {
			return "is no longer offered by its server";
		}
		return switch (tool.getRiskLevel()) {
			case UNCLASSIFIED -> "is UNCLASSIFIED, only SAFE tools can be used";
			case SENSITIVE -> "is SENSITIVE and would need approval, which comes in a later phase";
			case SAFE -> tool.hasUsableName() ? null
					: "has a name that models cannot use: server slug and tool name together must be at most "
							+ McpTool.MAX_QUALIFIED_NAME + " letters, digits, '_', '-' or '.'";
		};
	}

	private AgentResponse save(Agent agent, AgentRequest request) {
		int highest = properties.runs().maxSteps();
		if (request.maxSteps() != null && request.maxSteps() > highest) {
			throw AppException.invalidField("maxSteps", "must be at most " + highest);
		}
		if (agents.existsBySlugAndIdNot(request.slug(), agent.getId() == null ? NO_ID : agent.getId())) {
			throw new ResourceAlreadyExistException(ErrorMessages.E016);
		}
		agent.setName(request.name());
		agent.setSlug(request.slug());
		agent.setDescription(request.description());
		agent.setSystemPrompt(request.systemPrompt());
		agent.setModel(request.model() == null || request.model().isBlank() ? null : request.model());
		agent.setMaxSteps(request.maxSteps());
		if (request.enabled() != null) {
			agent.setEnabled(request.enabled());
		}
		try {
			agents.saveAndFlush(agent);
		}
		catch (DataIntegrityViolationException ex) {
			throw new ResourceAlreadyExistException(ErrorMessages.E016);
		}
		return toResponse(agent);
	}

	private AgentResponse toResponse(Agent agent) {
		return AgentResponse.from(agent,
				agentTools.findByAgentIds(List.of(agent.getId())).stream().map(AgentTool::getTool).toList());
	}

	private Agent lock(Long id) {
		return agents.lockById(id).orElseThrow(() -> new ResourceNotFoundException(ErrorMessages.E015, id));
	}

}
