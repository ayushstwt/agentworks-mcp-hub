package com.ayushstwt.mcphub.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.constants.McpServerStatus;
import com.ayushstwt.mcphub.dto.McpServerResponse;
import com.ayushstwt.mcphub.entity.McpServer;
import com.ayushstwt.mcphub.entity.McpTool;
import com.ayushstwt.mcphub.exception.ResourceAlreadyExistException;
import com.ayushstwt.mcphub.exception.ResourceNotFoundException;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.registry.DiscoveredTool;
import com.ayushstwt.mcphub.registry.DiscoveryResult;
import com.ayushstwt.mcphub.repository.McpServerRepository;
import com.ayushstwt.mcphub.repository.McpToolRepository;
import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The short database transactions of the registry. Nothing in here may use the network. */
@Component
@RequiredArgsConstructor
public class McpRegistryStore {

	private static final long NO_ID = -1;

	private final McpServerRepository servers;

	private final McpToolRepository tools;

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

	/** If the change affects the connection, the last check no longer counts. */
	@Transactional
	public McpServerResponse update(Long id, String name, String slug, Consumer<McpServer> connectionChange) {
		McpServer server = get(id);
		checkUnique(name, slug, id);
		server.setName(name);
		server.setSlug(slug);
		List<Object> before = connectionOf(server);
		connectionChange.accept(server);
		if (!before.equals(connectionOf(server))) {
			server.setStatus(McpServerStatus.NEVER_CHECKED);
			server.setLastCheckedAt(null);
			server.setLastError(null);
			server.setDiscoveryComplete(false);
		}
		return toResponse(servers.saveAndFlush(server));
	}

	@Transactional
	public void delete(Long id) {
		McpServer server = get(id);
		server.setDeleted(true);
		server.setAuthSecretEncrypted(null);
		servers.saveAndFlush(server);
		tools.softDeleteByServerId(id, Instant.now());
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
		mergeTools(server, result, now);
		return toResponse(servers.saveAndFlush(server));
	}

	private void mergeTools(McpServer server, DiscoveryResult result, Instant now) {
		Map<String, McpTool> known = tools.findByServerId(server.getId())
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
	}

	private void checkUnique(String name, String slug, long exceptId) {
		if (servers.isNameOrSlugTaken(name, slug, exceptId)) {
			throw new ResourceAlreadyExistException(ErrorMessages.E003);
		}
	}

	private McpServerResponse toResponse(McpServer server) {
		return McpServerResponse.from(server, tools.countByServerIdAndRemovedAtIsNull(server.getId()));
	}

	private static List<Object> connectionOf(McpServer server) {
		return List.of(server.getBaseUrl(), server.getEndpointPath(), server.getTransport(), server.getProtocol(),
				Objects.toString(server.getAuthHeaderName(), ""),
				Objects.toString(server.getAuthSecretEncrypted(), ""));
	}

}
