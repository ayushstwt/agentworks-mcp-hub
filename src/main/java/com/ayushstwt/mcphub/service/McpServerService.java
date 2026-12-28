package com.ayushstwt.mcphub.service;

import java.net.URI;
import java.util.Objects;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.constants.McpProtocol;
import com.ayushstwt.mcphub.constants.McpTransportType;
import com.ayushstwt.mcphub.constants.ToolResetReason;
import com.ayushstwt.mcphub.dto.CreateMcpServerRequest;
import com.ayushstwt.mcphub.dto.McpServerResponse;
import com.ayushstwt.mcphub.dto.UpdateMcpServerRequest;
import com.ayushstwt.mcphub.entity.McpServer;
import com.ayushstwt.mcphub.exception.AppException;
import com.ayushstwt.mcphub.exception.ResourceAlreadyExistException;
import com.ayushstwt.mcphub.exception.ServiceException;
import com.ayushstwt.mcphub.registry.McpServerConnector;
import com.ayushstwt.mcphub.registry.ServerUrlValidator;
import com.ayushstwt.mcphub.registry.UrlGuard;
import com.ayushstwt.mcphub.security.SecretCipher;
import lombok.RequiredArgsConstructor;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * Manages the registered servers. Not transactional on purpose: DNS lookups and connections happen
 * here, between the transactions of {@link McpRegistryStore}.
 */
@Service
@RequiredArgsConstructor
public class McpServerService {

	private final McpRegistryStore store;

	private final McpServerConnector connector;

	private final ServerUrlValidator urlValidator;

	private final UrlGuard urlGuard;

	private final SecretCipher secretCipher;

	/** Saves the server, then tries to read its tools. It stays saved if that fails. */
	public McpServerResponse register(CreateMcpServerRequest request) {
		Settings settings = validate(request.baseUrl(), request.endpointPath(), request.transport(),
				request.protocol(), request.authHeaderName(), request.authSecret());
		if (settings.authHeaderName() != null && settings.encryptedSecret() == null) {
			throw AppException.invalidField("authSecret", "is required when authHeaderName is set");
		}
		McpServer server = new McpServer();
		server.setName(request.name());
		server.setSlug(request.slug());
		settings.applyTo(server);
		McpServer saved;
		try {
			saved = store.create(server);
		}
		catch (DataIntegrityViolationException ex) {
			throw new ResourceAlreadyExistException(ErrorMessages.E003);
		}
		return store.applyDiscovery(saved, connector.discover(saved), ToolResetReason.DEFINITION_CHANGED);
	}

	public McpServerResponse get(Long id) {
		return store.getResponse(id);
	}

	public Page<McpServerResponse> list(Pageable pageable) {
		return store.list(pageable);
	}

	/** Does not connect. The server has to be refreshed if its connection settings changed. */
	public McpServerResponse update(Long id, UpdateMcpServerRequest request) {
		store.get(id);
		Settings settings = validate(request.baseUrl(), request.endpointPath(), request.transport(),
				request.protocol(), request.authHeaderName(), request.authSecret());
		try {
			return store.update(id, request.name(), request.slug(), settings::applyTo);
		}
		catch (DataIntegrityViolationException ex) {
			throw new ResourceAlreadyExistException(ErrorMessages.E003);
		}
	}

	public void delete(Long id) {
		store.delete(id);
	}

	public McpServerResponse refresh(Long id) {
		McpServer server = store.get(id);
		return store.applyDiscovery(server, connector.discover(server), ToolResetReason.DEFINITION_CHANGED);
	}

	private Settings validate(String baseUrl, String endpointPath, McpTransportType transport, McpProtocol protocol,
			String authHeaderName, String authSecret) {
		if (protocol != null && protocol != McpProtocol.LEGACY) {
			throw new ServiceException(ErrorMessages.E009, protocol);
		}
		String header = authHeaderName == null || authHeaderName.isBlank() ? null : authHeaderName;
		if (header != null) {
			urlValidator.checkAuthHeaderName(header);
		}
		else if (authSecret != null) {
			throw AppException.invalidField("authHeaderName", "is required when authSecret is set");
		}
		String normalizedUrl = urlValidator.normalizeBaseUrl(baseUrl);
		String normalizedPath = urlValidator.normalizeEndpointPath(endpointPath);
		urlGuard.check(URI.create(normalizedUrl).getHost());
		return new Settings(normalizedUrl, normalizedPath,
				transport == null ? McpTransportType.STREAMABLE_HTTP : transport, header,
				authSecret == null ? null : secretCipher.encrypt(authSecret));
	}

	/** Checked connection settings with the secret already encrypted. */
	private record Settings(String baseUrl, String endpointPath, McpTransportType transport, String authHeaderName,
			String encryptedSecret) {

		/** A stored secret is never kept for another address or header. */
		void applyTo(McpServer server) {
			boolean sameDestination = baseUrl.equals(server.getBaseUrl())
					&& endpointPath.equals(server.getEndpointPath())
					&& Objects.equals(authHeaderName, server.getAuthHeaderName());
			server.setBaseUrl(baseUrl);
			server.setEndpointPath(endpointPath);
			server.setTransport(transport);
			server.setProtocol(McpProtocol.LEGACY);
			server.setAuthHeaderName(authHeaderName);
			if (encryptedSecret != null || !sameDestination) {
				server.setAuthSecretEncrypted(encryptedSecret);
			}
		}

	}

}
