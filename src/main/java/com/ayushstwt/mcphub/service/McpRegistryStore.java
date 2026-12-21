package com.ayushstwt.mcphub.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.constants.McpServerStatus;
import com.ayushstwt.mcphub.constants.ToolRiskLevel;
import com.ayushstwt.mcphub.dto.McpServerResponse;
import com.ayushstwt.mcphub.dto.McpToolResponse;
import com.ayushstwt.mcphub.entity.McpServer;
import com.ayushstwt.mcphub.entity.McpTool;
import com.ayushstwt.mcphub.exception.ResourceAlreadyExistException;
import com.ayushstwt.mcphub.exception.ResourceNotFoundException;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.registry.DiscoveredTool;
import com.ayushstwt.mcphub.registry.DiscoveryResult;
import com.ayushstwt.mcphub.repository.AgentToolRepository;
import com.ayushstwt.mcphub.repository.McpServerRepository;
import com.ayushstwt.mcphub.repository.McpToolRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The short database transactions of the registry. Nothing in here may use the network. */
@Slf4j
@Component
@RequiredArgsConstructor
public class McpRegistryStore {

	private static final long NO_ID = -1;

	private final McpServerRepository servers;

	private final McpToolRepository tools;

	private final AgentToolRepository agentTools;

	@Transactional
	public McpServer create(McpServer server) {
		checkUnique(server.getName(), server.getSlug(), NO_ID);
		return servers.saveAndFlush(server);
	}

	@Transactional(readOnly = true)
	public McpServer get(Long id) {
		return servers.findById(id).orElseThrow(() -> new ResourceNotFoundException(ErrorMessages.E002, id));
	}

	@Transactional(readOnly = true)
	public McpServerResponse getResponse(Long id) {
		return toResponse(get(id));
	}

	@Transactional(readOnly = true)
	public Page<McpServerResponse> list(Pageable pageable) {
		Page<McpServer> page = servers.findAll(pageable);
		Map<Long, Long> counts = tools.countOffered(page.map(McpServer::getId).getContent())
			.stream()
			.collect(Collectors.toMap(McpToolRepository.ToolCount::getServerId,
					McpToolRepository.ToolCount::getToolCount));
		return page.map(server -> McpServerResponse.from(server, counts.getOrDefault(server.getId(), 0L)));
	}

	/**
	 * If the change affects the connection, the last check no longer counts. If it leads to another
	 * address or uses another header, the tools have to be classified again.
	 */
	@Transactional
	public McpServerResponse update(Long id, String name, String slug, Consumer<McpServer> connectionChange) {
		McpServer server = get(id);
		checkUnique(name, slug, id);
		server.setName(name);
		server.setSlug(slug);
		List<Object> before = connectionOf(server);
		List<Object> destination = destinationOf(server);
		connectionChange.accept(server);
		if (!before.equals(connectionOf(server))) {
			server.setStatus(McpServerStatus.NEVER_CHECKED);
			server.setLastCheckedAt(null);
			server.setLastError(null);
			server.setDiscoveryComplete(false);
		}
		List<McpTool> reset = List.of();
		if (!destination.equals(destinationOf(server))) {
			reset = tools.lockByServerId(id)
				.stream()
				.filter(tool -> tool.getRiskLevel() != ToolRiskLevel.UNCLASSIFIED)
				.toList();
			reset(server, reset, "its server's address or header changed");
		}
		return toResponse(servers.saveAndFlush(server), reset);
	}

	@Transactional
	public void delete(Long id) {
		McpServer server = get(id);
		// Tools before server, in the same order as applyDiscovery, so that the two cannot block each other.
		agentTools.deleteByToolIds(tools.lockByServerId(id).stream().map(McpTool::getId).toList());
		tools.softDeleteByServerId(id, Instant.now());
		server.setDeleted(true);
		server.setAuthSecretEncrypted(null);
		servers.saveAndFlush(server);
	}

	/**
	 * Saves what was found on the server.
	 *
	 * @param checked the server as it was when the check started; if it has changed since, the
	 * result is refused
	 */
	@Transactional
	public McpServerResponse applyDiscovery(McpServer checked, DiscoveryResult result) {
		McpServer server = get(checked.getId());
		if (server.getVersion() != checked.getVersion()) {
			throw new ServiceException(ErrorMessages.E011);
		}
		Instant now = Instant.now();
		server.setStatus(result.reachable() ? McpServerStatus.REACHABLE : McpServerStatus.UNREACHABLE);
		server.setLastCheckedAt(now);
		server.setLastError(result.problem() == null ? null : result.problem().getMessage());
		server.setDiscoveryComplete(result.complete());
		List<McpTool> reset = mergeTools(server, result, now);
		return toResponse(servers.saveAndFlush(server), reset);
	}

	/** An UNCLASSIFIED tool is taken away from all agents. */
	@Transactional
	public McpToolResponse classify(Long toolId, ToolRiskLevel riskLevel) {
		McpTool tool = tools.lockByIds(List.of(toolId))
			.stream()
			.filter(found -> found.getRemovedAt() == null)
			.findFirst()
			.orElseThrow(() -> new ResourceNotFoundException(ErrorMessages.E017, toolId));
		tool.setRiskLevel(riskLevel);
		tools.saveAndFlush(tool);
		if (riskLevel == ToolRiskLevel.UNCLASSIFIED) {
			agentTools.deleteByToolIds(List.of(toolId));
		}
		log.info("Tool {} of server {} was classified as {}", toolId, tool.getServer().getSlug(), riskLevel);
		return McpToolResponse.from(tool);
	}

	/** Returns the tools whose definition changed. */
	private List<McpTool> mergeTools(McpServer server, DiscoveryResult result, Instant now) {
		List<McpTool> changed = new ArrayList<>();
		Map<String, McpTool> known = tools.lockByServerId(server.getId())
			.stream()
			.collect(Collectors.toMap(McpTool::getName, Function.identity()));
		for (DiscoveredTool found : result.tools()) {
			McpTool tool = known.remove(found.name());
			if (tool == null) {
				tool = new McpTool();
				tool.setServer(server);
				tool.setName(found.name());
				tool.setDiscoveredAt(now);
			}
			else if (tool.getRemovedAt() != null) {
				tool.setRemovedAt(null);
				tool.setDiscoveredAt(now);
			}
			if (!found.definitionHash().equals(tool.getDefinitionHash())) {
				// A tool without a hash is either new or was found before hashes existed.
				if (tool.getDefinitionHash() != null || tool.getRiskLevel() != ToolRiskLevel.UNCLASSIFIED) {
					changed.add(tool);
				}
				tool.setDefinitionHash(found.definitionHash());
			}
			tool.setTitle(found.title());
			tool.setDescription(found.description());
			tool.setDescriptionTruncated(found.descriptionTruncated());
			if (!Objects.equals(tool.getInputSchema(), found.inputSchema())) {
				tool.setInputSchema(found.inputSchema());
			}
			tools.save(tool);
		}
		if (result.complete()) {
			known.values().stream().filter(tool -> tool.getRemovedAt() == null).forEach(tool -> tool.setRemovedAt(now));
		}
		reset(server, changed, "its definition changed");
		return changed;
	}

	private void reset(McpServer server, List<McpTool> changed, String reason) {
		if (changed.isEmpty()) {
			return;
		}
		changed.forEach(tool -> tool.setRiskLevel(ToolRiskLevel.UNCLASSIFIED));
		tools.saveAllAndFlush(changed);
		agentTools.deleteByToolIds(changed.stream().map(McpTool::getId).toList());
		changed.forEach(tool -> log.info("Tool {} of server {} was reset to UNCLASSIFIED and detached: {}",
				tool.getId(), server.getSlug(), reason));
	}

	private void checkUnique(String name, String slug, long exceptId) {
		if (servers.isNameOrSlugTaken(name, slug, exceptId)) {
			throw new ResourceAlreadyExistException(ErrorMessages.E003);
		}
	}

	private McpServerResponse toResponse(McpServer server) {
		return toResponse(server, List.of());
	}

	private McpServerResponse toResponse(McpServer server, List<McpTool> reset) {
		return McpServerResponse.from(server, tools.countByServerIdAndRemovedAtIsNull(server.getId()),
				reset.stream().map(McpTool::getQualifiedName).toList());
	}

	private static List<Object> destinationOf(McpServer server) {
		return List.of(server.getBaseUrl(), server.getEndpointPath(),
				Objects.toString(server.getAuthHeaderName(), ""));
	}

	private static List<Object> connectionOf(McpServer server) {
		return List.of(server.getBaseUrl(), server.getEndpointPath(), server.getTransport(), server.getProtocol(),
				Objects.toString(server.getAuthHeaderName(), ""),
				Objects.toString(server.getAuthSecretEncrypted(), ""));
	}

}
