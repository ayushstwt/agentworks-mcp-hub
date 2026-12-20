package com.ayushstwt.mcphub.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/** Writes the standard error body for requests that are stopped before they reach a controller. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApiErrorWriter {

	private final JsonMapper jsonMapper;

	public void write(HttpServletRequest request, HttpServletResponse response, ErrorMessages error)
			throws IOException {
		log.warn("{} before reaching a controller", error.name());
		response.setStatus(error.getHttpStatus().value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8);
		response.getWriter()
			.write(jsonMapper.writeValueAsString(
					ApiResponse.error(error.name(), error.getMessage(), request.getRequestURI())));
	}

}
