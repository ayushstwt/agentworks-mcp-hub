package com.ayushstwt.mcphub.exception;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.dto.ApiError;
import com.ayushstwt.mcphub.dto.ApiResponse;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every exception into the standard error body. Spring's own 4xx exceptions arrive through
 * {@link #handleExceptionInternal}. Exception messages are not logged, because they can contain
 * rejected input such as a credential.
 */
@Slf4j
@RestControllerAdvice
public class ControllerExceptionHandler extends ResponseEntityExceptionHandler {

	private static final int MAX_FRAMES = 25;

	private static final int MAX_CAUSES = 5;

	@ExceptionHandler(BaseException.class)
	ResponseEntity<Object> handleBase(BaseException ex, WebRequest request) {
		return reject(ex.getErrorMessage(), ex.getMessage(), ex.getErrors(), request);
	}

	@ExceptionHandler(ConstraintViolationException.class)
	ResponseEntity<Object> handleConstraints(ConstraintViolationException ex, WebRequest request) {
		return invalid(ex.getConstraintViolations()
			.stream()
			.map(violation -> new ApiError(violation.getPropertyPath().toString(), violation.getMessage()))
			.toList(), request);
	}

	@ExceptionHandler(OptimisticLockingFailureException.class)
	ResponseEntity<Object> handleConcurrentChange(WebRequest request) {
		return reject(ErrorMessages.E011, ErrorMessages.E011.getMessage(), null, request);
	}

	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<Object> handleAccessDenied(WebRequest request) {
		return reject(ErrorMessages.E010, ErrorMessages.E010.getMessage(), null, request);
	}

	@ExceptionHandler(AuthenticationException.class)
	ResponseEntity<Object> handleNotAuthenticated(WebRequest request) {
		return reject(ErrorMessages.E004, ErrorMessages.E004.getMessage(), null, request);
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
		log.error("Unexpected error on {}: {}", path(request), describe(ex));
		ErrorMessages error = ErrorMessages.INTERNAL_ERROR;
		return body(error, error.getHttpStatus(), error.getMessage(), null, HttpHeaders.EMPTY, request);
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		return invalid(ex.getBindingResult()
			.getAllErrors()
			.stream()
			.map(error -> new ApiError(error instanceof FieldError field ? field.getField() : error.getObjectName(),
					error.getDefaultMessage()))
			.toList(), request);
	}

	@Override
	protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		return invalid(ex.getParameterValidationResults()
			.stream()
			.flatMap(result -> result.getResolvableErrors()
				.stream()
				.map(error -> new ApiError(result.getMethodParameter().getParameterName(), error.getDefaultMessage())))
			.toList(), request);
	}

	@Override
	protected ResponseEntity<Object> handleMissingServletRequestParameter(MissingServletRequestParameterException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		return invalid(List.of(new ApiError(ex.getParameterName(), "is required")), request);
	}

	@Override
	protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		String field = ex instanceof MethodArgumentTypeMismatchException mismatch ? mismatch.getName()
				: ex.getPropertyName();
		return invalid(List.of(new ApiError(field, "has an invalid value")), request);
	}

	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		if (status.is5xxServerError()) {
			return handleUnexpected(ex, request);
		}
		ErrorMessages error = switch (status.value()) {
			case 404 -> ErrorMessages.E001;
			case 405 -> ErrorMessages.E012;
			case 406 -> ErrorMessages.E013;
			case 415 -> ErrorMessages.E014;
			default -> ErrorMessages.E006;
		};
		log.warn("{} on {}", error.name(), path(request));
		return body(error, status, error.getMessage(), null, headers, request);
	}

	private ResponseEntity<Object> invalid(List<ApiError> errors, WebRequest request) {
		return reject(ErrorMessages.E005, ErrorMessages.E005.getMessage(), errors, request);
	}

	private ResponseEntity<Object> reject(ErrorMessages error, String message, List<ApiError> errors,
			WebRequest request) {
		log.warn("{} on {}", error.name(), path(request));
		return body(error, error.getHttpStatus(), message, errors, HttpHeaders.EMPTY, request);
	}

	private static ResponseEntity<Object> body(ErrorMessages error, HttpStatusCode status, String message,
			List<ApiError> errors, HttpHeaders headers, WebRequest request) {
		// Setting the content type makes sure the body is written whatever the Accept header says.
		return ResponseEntity.status(status)
			.headers(headers)
			.contentType(MediaType.APPLICATION_JSON)
			.body(ApiResponse.error(error.name(), message, errors, path(request)));
	}

	private static String path(WebRequest request) {
		return ((ServletWebRequest) request).getRequest().getRequestURI();
	}

	/** The stack trace with exception types but without their messages. */
	private static String describe(Throwable ex) {
		StringBuilder text = new StringBuilder();
		int depth = 0;
		for (Throwable cause = ex; cause != null && depth < MAX_CAUSES; cause = cause.getCause(), depth++) {
			text.append(depth == 0 ? "" : "\nCaused by: ").append(cause.getClass().getName());
			text.append(Arrays.stream(cause.getStackTrace())
				.limit(MAX_FRAMES)
				.map(frame -> "\n\tat " + frame)
				.collect(Collectors.joining()));
		}
		return text.toString();
	}

}
