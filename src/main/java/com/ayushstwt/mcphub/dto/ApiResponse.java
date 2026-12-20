package com.ayushstwt.mcphub.dto;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/** The body of every response. {@code data} is always present and null on errors. */
public record ApiResponse<T>(
		@Schema(example = "success") String status,
		String message,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "Errors only") String errorCode,
		@JsonInclude(JsonInclude.Include.ALWAYS) T data,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "Lists only") PageMetadata metadata,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "Details per field or item, if there are any") List<ApiError> errors,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "Errors only") String path,
		Instant timestamp) {

	public static <T> ApiResponse<T> success(String message, T data) {
		return success(message, data, null);
	}

	public static <T> ApiResponse<T> success(String message, T data, PageMetadata metadata) {
		return new ApiResponse<>("success", message, null, data, metadata, null, null, Instant.now());
	}

	public static <T> ApiResponse<T> error(String errorCode, String message, String path) {
		return error(errorCode, message, null, path);
	}

	public static <T> ApiResponse<T> error(String errorCode, String message, List<ApiError> errors, String path) {
		return new ApiResponse<>("error", message, errorCode, null, null, errors, path, Instant.now());
	}

}
