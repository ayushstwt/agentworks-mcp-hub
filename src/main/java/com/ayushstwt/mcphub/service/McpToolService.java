package com.ayushstwt.mcphub.service;

import java.util.Locale;

import com.ayushstwt.mcphub.constants.ToolRiskLevel;
import com.ayushstwt.mcphub.dto.McpToolResponse;
import com.ayushstwt.mcphub.repository.McpToolRepository;
import lombok.RequiredArgsConstructor;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The tool catalog. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class McpToolService {

	private final McpRegistryStore store;

	private final McpToolRepository tools;

	@Transactional
	public McpToolResponse classify(Long toolId, ToolRiskLevel riskLevel, String reviewedHash) {
		return store.classify(toolId, riskLevel, reviewedHash);
	}

	/** Server and name are optional. Tools that are no longer offered are only included on request. */
	public Page<McpToolResponse> search(Long serverId, String nameContains, boolean includeRemoved,
			Pageable pageable) {
		String text = nameContains == null ? "" : nameContains.toLowerCase(Locale.ROOT);
		String escaped = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
		return tools.search(serverId, "%" + escaped + "%", includeRemoved, pageable).map(McpToolResponse::from);
	}

	public Page<McpToolResponse> listByServer(Long serverId, Pageable pageable) {
		store.get(serverId);
		return search(serverId, null, false, pageable);
	}

}
