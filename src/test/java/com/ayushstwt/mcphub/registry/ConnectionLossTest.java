package com.ayushstwt.mcphub.registry;

import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.BindException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.ProtocolException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.UnresolvedAddressException;
import java.time.Duration;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.exception.AppException;
import io.modelcontextprotocol.client.transport.McpHttpClientTransportAuthorizationException;
import io.modelcontextprotocol.spec.McpTransportException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** Uses constructed exceptions only, so that every system checks the errors of all systems. */
class ConnectionLossTest {

	private static final String NO_ANSWER = "HTTP/1.1 header parser received no bytes";

	private static final String ABORTED = "An established connection was aborted by the software in your host machine";

	static Stream<Throwable> lossesByType() {
		return Stream.of(new ConnectException("Connection refused"), new HttpConnectTimeoutException("connect timed out"),
				new SocketException("any text"), new SocketException(), new NoRouteToHostException(), new BindException(),
				new ClosedChannelException(), new AsynchronousCloseException(), new EOFException());
	}

	@ParameterizedTest
	@MethodSource("lossesByType")
	void recognizesTheTypeAtAnyDepth(Throwable loss) {
		assertLossAtAnyDepth(loss);
	}

	@ParameterizedTest
	@ValueSource(strings = { "Connection reset", "Connection reset by peer", "Broken pipe",
			"Software caused connection abort", ABORTED,
			"An existing connection was forcibly closed by the remote host" })
	void recognizesTheTextOfAPlainIoExceptionAtAnyDepth(String text) {
		assertLossAtAnyDepth(new IOException(text));

		assertThat(ConnectionLoss.isCauseOf(new IOException("The server said: " + text))).as("part of a text").isFalse();
		assertThat(ConnectionLoss.isCauseOf(new RuntimeException(text))).as("another type").isFalse();
		assertThat(ConnectionLoss.isCauseOf(new SSLException(text))).as("a subclass").isFalse();
	}

	/** Recorded on Windows with JDK 21 and MCP SDK 2.2.1. */
	static Stream<Throwable> recordedLosses() {
		return Stream.of(
				// Reset, noticed while writing and while reading
				initializing(new IOException(NO_ANSWER, new IOException("Connection reset by peer"))),
				initializing(new IOException(NO_ANSWER, new SocketException("Connection reset"))),
				// Aborted
				initializing(new IOException(NO_ANSWER, new IOException(ABORTED))),
				// Closed or reset before, in and after the header
				initializing(new IOException(NO_ANSWER, new EOFException("EOF reached while reading"))),
				initializing(new IOException("parsing HTTP/1.1 header, receiving [Conte], parser state [HEADER]",
						new SocketException("Connection reset"))),
				initializing(new IOException("fixed content-length: 500, bytes received: 5",
						new EOFException("EOF reached while reading"))),
				// Closed port, unknown host, reset in the TLS handshake
				initializing(caused(new ConnectException(), new ClosedChannelException())),
				initializing(caused(new ConnectException(), new UnresolvedAddressException())),
				initializing(new SSLHandshakeException("Remote host terminated the handshake",
						new SocketException("Connection reset"))),
				// Reading the tool list
				new RuntimeException(new IOException(NO_ANSWER, new EOFException("EOF reached while reading"))));
	}

	@ParameterizedTest
	@MethodSource("recordedLosses")
	void recognizesRecordedLosses(Throwable failure) {
		assertThat(ConnectionLoss.isCauseOf(failure)).isTrue();
	}

	static Stream<Throwable> finalErrors() {
		return Stream.of(new TimeoutException("Did not observe any item"), new HttpTimeoutException("request timed out"),
				new SocketTimeoutException("Read timed out"),
				new McpHttpClientTransportAuthorizationException("Authorization error", null, null),
				new AppException(ErrorMessages.E008), new ProtocolException("Invalid status line"));
	}

	@ParameterizedTest
	@MethodSource("finalErrors")
	void finalErrorsWinOverALossAboveOrBelowThem(Throwable error) {
		for (int depth : new int[] { 0, 1, 5, 15 }) {
			assertThat(ConnectionLoss.isCauseOf(wrapped(error, depth))).as("depth %d", depth).isFalse();
		}
		assertThat(ConnectionLoss.isCauseOf(new IOException("Connection reset", error))).as("loss above").isFalse();
		assertThat(ConnectionLoss.isCauseOf(caused(new SocketException(), error))).as("loss type above").isFalse();
		assertThat(ConnectionLoss.isCauseOf(caused(error, new SocketException()))).as("loss below").isFalse();
	}

	static Stream<Throwable> otherErrors() {
		return Stream.of(new McpTransportException("Received unexpected status code: 500"),
				new McpTransportException("Inbound response body exceeds the maximum allowed size of 1048576 bytes"),
				new McpTransportException("Error deserializing JSON-RPC message",
						new IOException("Failed to read value", new IllegalArgumentException("Unrecognized token"))),
				new RuntimeException("MCP session with server terminated"), new UnknownHostException("example.invalid"),
				new SSLException("Unrecognized SSL message, plaintext connection?"),
				new SSLHandshakeException("PKIX path building failed"), new IOException(), new IOException("other"));
	}

	@ParameterizedTest
	@MethodSource("otherErrors")
	void whatIsNotKnownIsFinal(Throwable error) {
		assertThat(ConnectionLoss.isCauseOf(initializing(error))).isFalse();
	}

	@Test
	void recognizesATranslatedTextBeforeTheFirstByteOfAnAnswer() {
		assertLossAtAnyDepth(new IOException(NO_ANSWER, new IOException("Eine bestehende Verbindung wurde abgebrochen")));
		assertLossAtAnyDepth(new IOException(NO_ANSWER, new IOException()));
	}

	static Stream<Throwable> notTheTranslatedCase() {
		IOException translated = new IOException("Eine bestehende Verbindung wurde abgebrochen");
		return Stream.of(translated, new IOException(NO_ANSWER), new IOException("other wrapper", translated),
				new IOException(NO_ANSWER + ".", translated), new RuntimeException(NO_ANSWER, translated),
				new IOException(NO_ANSWER, new SSLException("Unrecognized SSL message, plaintext connection?")),
				new IOException(NO_ANSWER, new IOException("has a cause", new IllegalStateException())),
				new IOException(NO_ANSWER, new RuntimeException(translated)));
	}

	@ParameterizedTest
	@MethodSource("notTheTranslatedCase")
	void theFallbackForTranslatedTextsIsNarrow(Throwable failure) {
		assertThat(ConnectionLoss.isCauseOf(initializing(failure))).isFalse();
	}

	@Test
	void endsForAChainThatLeadsBackToItself() {
		Exception first = new Exception("first");
		first.initCause(new Exception("second", new Exception("third", first)));
		SocketException loss = new SocketException();
		loss.initCause(new Exception("back", loss));

		assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
			assertThat(ConnectionLoss.isCauseOf(first)).isFalse();
			assertThat(ConnectionLoss.isCauseOf(loss)).isTrue();
		});
	}

	@Test
	void looksAtTheFirstTwentyOfAVeryDeepChain() {
		assertThat(ConnectionLoss.isCauseOf(wrapped(new SocketException(), 19))).isTrue();
		assertThat(ConnectionLoss.isCauseOf(wrapped(new SocketException(), 20))).isFalse();
		Throwable deep = wrapped(new SocketException(), 100_000);
		assertTimeoutPreemptively(Duration.ofSeconds(5),
				() -> assertThat(ConnectionLoss.isCauseOf(deep)).isFalse());
	}

	private static void assertLossAtAnyDepth(Throwable loss) {
		for (int depth : new int[] { 0, 1, 2, 5, 15 }) {
			assertThat(ConnectionLoss.isCauseOf(wrapped(loss, depth))).as("depth %d", depth).isTrue();
		}
		assertThat(ConnectionLoss.isCauseOf(new CompletionException(new UncheckedIOException(new IOException(loss)))))
			.isTrue();
	}

	private static Throwable initializing(Throwable cause) {
		return new RuntimeException("Client failed to initialize by explicit API call", cause);
	}

	private static Throwable wrapped(Throwable cause, int times) {
		Throwable result = cause;
		for (int i = 0; i < times; i++) {
			result = new RuntimeException("wrapper", result);
		}
		return result;
	}

	/** For types without a constructor that takes the cause. */
	private static Throwable caused(Throwable failure, Throwable cause) {
		return failure.initCause(cause);
	}

}
