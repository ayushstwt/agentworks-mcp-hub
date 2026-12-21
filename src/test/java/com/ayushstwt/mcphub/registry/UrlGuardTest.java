package com.ayushstwt.mcphub.registry;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.exception.AppException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class UrlGuardTest {

	private static final String PUBLIC_IP = "93.184.215.14";

	@ParameterizedTest
	@ValueSource(strings = { "127.0.0.1", "127.8.8.8", "10.0.0.1", "172.16.0.1", "172.31.255.255", "192.168.1.1",
			"100.64.0.1", "198.18.0.1", "0.0.0.0", "0.1.2.3", "169.254.1.1", "169.254.169.254", "100.100.100.200",
			"168.63.129.16", "224.0.0.1", "240.0.0.1", "255.255.255.255", "2130706433", "127.1",
			"[::1]", "[::]", "[fe80::1]", "[fc00::1]", "[fd12:3456::1]", "[fd00:ec2::254]", "[ff02::1]",
			"[::ffff:127.0.0.1]", "[::ffff:169.254.169.254]", "[::127.0.0.1]", "[::ffff:0:10.0.0.1]",
			"[64:ff9b::a9fe:a9fe]", "[64:ff9b:1::1]", "[2002:7f00:1::]", "[2001:0:1::1]" })
	void blocksInternalAddresses(String host) {
		assertBlocked(guard(false, List.of(), HostResolver.SYSTEM), host);
	}

	@ParameterizedTest
	@ValueSource(strings = { PUBLIC_IP, "172.32.0.1", "100.128.0.1", "[2606:4700::1111]", "[64:ff9b::5db8:d70e]" })
	void allowsPublicAddresses(String host) {
		assertThatCode(() -> guard(false, List.of(), HostResolver.SYSTEM).check(host)).doesNotThrowAnyException();
	}

	@Test
	void blocksAHostNameThatResolvesToAPrivateAddress() {
		assertBlocked(guard(false, List.of(), resolvingTo("10.0.0.5")), "mcp.example.com");
	}

	@Test
	void blocksAHostNameIfAnyOfItsAddressesIsPrivate() {
		assertBlocked(guard(false, List.of(), resolvingTo(PUBLIC_IP, "10.0.0.5")), "mcp.example.com");
	}

	@Test
	void letsAnUnknownHostPassBecauseItCannotBeContacted() {
		UrlGuard guard = guard(false, List.of(), host -> {
			throw new UnknownHostException(host);
		});
		assertThatCode(() -> guard.check("mcp.example.com")).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void allowsAListedHostWithAPrivateAddress(boolean strict) {
		UrlGuard guard = guard(strict, List.of("Tools.Internal"), resolvingTo("10.0.0.5"));
		assertThatCode(() -> guard.check("tools.internal.")).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@ValueSource(strings = { "169.254.169.254", "169.254.1.1", "100.100.100.200", "fd00:ec2::254", "0.0.0.0" })
	void blocksMetadataAndLinkLocalAddressesEvenIfListed(String address) {
		assertBlocked(guard(false, List.of("tools.internal"), resolvingTo(address)), "tools.internal");
		assertBlocked(guard(true, List.of("tools.internal"), resolvingTo(address)), "tools.internal");
	}

	@Test
	void strictModeBlocksUnlistedPublicHostsWithoutLookingThemUp() {
		UrlGuard guard = guard(true, List.of("mcp.example.com"), resolvingTo(PUBLIC_IP));
		assertThatCode(() -> guard.check("mcp.example.com")).doesNotThrowAnyException();

		UrlGuard noLookup = guard(true, List.of(), host -> {
			throw new AssertionError("must not be looked up");
		});
		assertBlocked(noLookup, "other.example.com");
	}

	private static void assertBlocked(UrlGuard guard, String host) {
		assertThatExceptionOfType(AppException.class).isThrownBy(() -> guard.check(host))
			.withMessage("Server address is not allowed")
			.returns(ErrorMessages.E008, AppException::getErrorMessage);
	}

	private static HostResolver resolvingTo(String... addresses) {
		return host -> {
			InetAddress[] result = new InetAddress[addresses.length];
			for (int i = 0; i < addresses.length; i++) {
				result[i] = InetAddress.getByName(addresses[i]);
			}
			return result;
		};
	}

	private static UrlGuard guard(boolean strict, List<String> allowedHosts, HostResolver resolver) {
		return new UrlGuard(new McpHubProperties.Registry(strict, allowedHosts, Duration.ofSeconds(1),
				Duration.ofSeconds(1), Duration.ofSeconds(1), 1, 1, 1, DataSize.ofMegabytes(1), 1), resolver);
	}

}
