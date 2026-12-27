package com.ayushstwt.mcphub.registry;

import java.io.EOFException;
import java.io.IOException;
import java.net.ProtocolException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.ClosedChannelException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

import com.ayushstwt.mcphub.exception.BaseException;
import io.modelcontextprotocol.client.transport.McpHttpClientTransportAuthorizationException;

/**
 * Tells whether a request failed because the connection could not be opened or was lost. Not for a
 * server that is just slow, nor for any answer it gave. Whatever is not known here is final.
 */
final class ConnectionLoss {

	/** Also what ends the search in a chain that leads back to itself. */
	private static final int MAX_DEPTH = 20;

	/**
	 * The JDK reports a loss as a plain IOException if it notices it while writing, or if Windows
	 * aborted the connection. Then only the text tells it from other errors.
	 */
	private static final Set<String> LOSS_TEXTS = Set.of(
			// Written by the JDK itself
			"Connection reset", "Connection reset by peer",
			// Linux and macOS
			"Broken pipe", "Software caused connection abort",
			// Windows
			"An established connection was aborted by the software in your host machine",
			"An existing connection was forcibly closed by the remote host");

	/** What the JDK's HTTP client puts around any error that comes before the first byte of an answer. */
	private static final String NO_ANSWER = "HTTP/1.1 header parser received no bytes";

	private ConnectionLoss() {
	}

	static boolean isCauseOf(Throwable failure) {
		List<Throwable> chain = Stream.iterate(failure, cause -> cause != null, Throwable::getCause)
			.limit(MAX_DEPTH)
			.toList();
		if (chain.stream().anyMatch(ConnectionLoss::isFinal)) {
			return false;
		}
		return chain.stream()
			.anyMatch(cause -> isLossByType(cause) || isLossByText(cause) || isUnknownErrorBeforeAnswer(cause));
	}

	/** Wins over everything else in the chain. */
	private static boolean isFinal(Throwable cause) {
		return cause instanceof TimeoutException || cause instanceof SocketTimeoutException
				|| (cause instanceof HttpTimeoutException && !(cause instanceof HttpConnectTimeoutException))
				|| cause instanceof McpHttpClientTransportAuthorizationException || cause instanceof BaseException
				|| cause instanceof ProtocolException;
	}

	private static boolean isLossByType(Throwable cause) {
		return cause instanceof SocketException || cause instanceof HttpConnectTimeoutException
				|| cause instanceof ClosedChannelException || cause instanceof EOFException;
	}

	private static boolean isLossByText(Throwable cause) {
		return isPlain(cause) && cause.getMessage() != null && LOSS_TEXTS.contains(cause.getMessage());
	}

	/**
	 * A fallback for systems that translate their error texts, where {@link #LOSS_TEXTS} cannot
	 * match. The wrapper alone proves nothing, because TLS errors have it too, but those have a
	 * type of their own.
	 */
	private static boolean isUnknownErrorBeforeAnswer(Throwable cause) {
		return isPlain(cause) && NO_ANSWER.equals(cause.getMessage()) && isPlain(cause.getCause())
				&& cause.getCause().getCause() == null;
	}

	private static boolean isPlain(Throwable cause) {
		return cause != null && cause.getClass() == IOException.class;
	}

}
