package com.ayushstwt.mcphub.registry;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.exception.AppException;

import org.springframework.stereotype.Component;

/** Checks the form of the connection settings. Whether the address is allowed is up to {@link UrlGuard}. */
@Component
public class ServerUrlValidator {

	private static final String DEFAULT_ENDPOINT_PATH = "/mcp";

	/** Path characters only: no backslash, query, fragment or space. */
	private static final Pattern PATH = Pattern.compile("/[A-Za-z0-9\\-._~!$&'()*+,;=:@%/]*");

	private static final Pattern HEADER_NAME = Pattern.compile("[A-Za-z0-9!#$%&'*+.^_`|~-]+");

	/** Headers that control the connection or the MCP exchange. */
	private static final Set<String> RESERVED_HEADERS = Set.of("host", "connection", "content-length", "content-type",
			"content-encoding", "transfer-encoding", "accept", "expect", "upgrade", "te", "trailer", "keep-alive",
			"last-event-id", "origin", "via");

	/** Returns the base URL as scheme, host and optional port, without a trailing slash. */
	public String normalizeBaseUrl(String baseUrl) {
		URI uri = parse(baseUrl);
		String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
		boolean valid = (scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null
				&& uri.getRawUserInfo() == null && uri.getRawQuery() == null && uri.getRawFragment() == null
				&& (uri.getRawPath().isEmpty() || uri.getRawPath().equals("/")) && uri.getPort() != 0
				&& uri.getPort() <= 65535;
		if (!valid) {
			throw new AppException(ErrorMessages.E007);
		}
		return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT)
				+ (uri.getPort() == -1 ? "" : ":" + uri.getPort());
	}

	/** Returns the endpoint path, or {@code /mcp} if none is given. */
	public String normalizeEndpointPath(String endpointPath) {
		if (endpointPath == null || endpointPath.isBlank()) {
			return DEFAULT_ENDPOINT_PATH;
		}
		boolean valid = PATH.matcher(endpointPath).matches() && !endpointPath.contains("//");
		// A path that changes when normalized contains "." or ".." segments.
		if (!valid || !parse(endpointPath).normalize().toString().equals(endpointPath)) {
			throw new AppException(ErrorMessages.E007);
		}
		return endpointPath;
	}

	public void checkAuthHeaderName(String headerName) {
		String name = headerName.toLowerCase(Locale.ROOT);
		if (!HEADER_NAME.matcher(name).matches()) {
			throw AppException.invalidField("authHeaderName", "must be a valid HTTP header name");
		}
		if (RESERVED_HEADERS.contains(name) || name.startsWith("mcp-") || name.startsWith("proxy-")) {
			throw AppException.invalidField("authHeaderName", "must not be a reserved header");
		}
	}

	private static URI parse(String value) {
		try {
			return new URI(value);
		}
		catch (URISyntaxException ex) {
			throw new AppException(ErrorMessages.E007);
		}
	}

}
