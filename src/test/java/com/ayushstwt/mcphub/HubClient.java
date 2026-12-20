package com.ayushstwt.mcphub;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Calls the running application over HTTP and remembers every response body. */
class HubClient {

	static final String SERVERS = "/api/v1/mcp-servers";

	private static final JsonMapper JSON = JsonMapper.shared();

	private final HttpClient http = HttpClient.newHttpClient();

	private final List<String> bodies = new CopyOnWriteArrayList<>();

	private final int port;

	HubClient(int port) {
		this.port = port;
	}

	HttpResponse<String> get(String path) {
		return send("GET", path, null, HubTest.ADMIN_KEY);
	}

	HttpResponse<String> post(String path, String body) {
		return send("POST", path, body, HubTest.ADMIN_KEY);
	}

	HttpResponse<String> send(String method, String path, String body, String adminKey, String... headers) {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
			.method(method, body == null ? BodyPublishers.noBody() : BodyPublishers.ofString(body))
			.header("Content-Type", "application/json");
		if (adminKey != null) {
			request.header("X-Admin-Key", adminKey);
		}
		if (headers.length > 0) {
			request.headers(headers);
		}
		try {
			HttpResponse<String> response = http.send(request.build(), BodyHandlers.ofString());
			bodies.add(response.body());
			return response;
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	HttpResponse<String> put(String path, String body) {
		return send("PUT", path, body, HubTest.ADMIN_KEY);
	}

	List<String> bodies() {
		return bodies;
	}

	static JsonNode json(HttpResponse<String> response) {
		return JSON.readTree(response.body());
	}

	static String registration(String slug, String baseUrl, String authSecret) {
		return """
				{"name": "Server %1$s", "slug": "%1$s", "baseUrl": "%2$s",
				"authHeaderName": "Authorization", "authSecret": "%3$s"}""".formatted(slug, baseUrl, authSecret);
	}

	static String registration(String slug, String baseUrl) {
		return """
				{"name": "Server %1$s", "slug": "%1$s", "baseUrl": "%2$s"}""".formatted(slug, baseUrl);
	}

}
