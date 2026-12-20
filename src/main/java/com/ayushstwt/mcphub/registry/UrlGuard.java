package com.ayushstwt.mcphub.registry;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.exception.AppException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Keeps the hub from being used to reach internal addresses (SSRF). Loopback and private addresses
 * need the host to be listed in {@code mcphub.registry.allowed-hosts}. Link-local, metadata and
 * other special addresses are never allowed, listed or not.
 * <p>
 * The HTTP client looks the host up again when it connects, so a DNS answer that changes between
 * the check and the connection is not caught.
 */
@Component
public class UrlGuard {

	private enum AddressType {

		PUBLIC, INTERNAL, FORBIDDEN

	}

	/** Metadata addresses outside the link-local range: AWS over IPv6, Alibaba Cloud and Azure. */
	private static final Set<InetAddress> METADATA = Set.of(address("fd00:ec2::254"), address("fd00:ec2::23"),
			address("100.100.100.200"), address("168.63.129.16"));

	private final boolean strict;

	private final Set<String> allowedHosts;

	private final HostResolver resolver;

	@Autowired
	public UrlGuard(McpHubProperties properties) {
		this(properties.registry(), HostResolver.SYSTEM);
	}

	UrlGuard(McpHubProperties.Registry properties, HostResolver resolver) {
		this.strict = properties.strict();
		this.allowedHosts = properties.allowedHosts().stream().map(UrlGuard::normalize).collect(Collectors.toSet());
		this.resolver = resolver;
	}

	/**
	 * Rejects a host that must not be contacted. A host that cannot be resolved passes, because
	 * there is nothing to connect to.
	 */
	public void check(String host) {
		String normalized = normalize(host);
		boolean listed = allowedHosts.contains(normalized);
		if (strict && !listed) {
			throw new AppException(ErrorMessages.E008);
		}
		InetAddress[] addresses;
		try {
			addresses = resolver.resolve(normalized);
		}
		catch (UnknownHostException ex) {
			return;
		}
		boolean allowed = Arrays.stream(addresses).map(UrlGuard::typeOf).allMatch(type -> switch (type) {
			case PUBLIC -> true;
			case INTERNAL -> listed;
			case FORBIDDEN -> false;
		});
		if (!allowed) {
			throw new AppException(ErrorMessages.E008);
		}
	}

	private static String normalize(String host) {
		String result = host.trim().toLowerCase(Locale.ROOT);
		if (result.startsWith("[") && result.endsWith("]")) {
			result = result.substring(1, result.length() - 1);
		}
		return result.endsWith(".") ? result.substring(0, result.length() - 1) : result;
	}

	private static AddressType typeOf(InetAddress address) {
		if (METADATA.contains(address) || address.isLinkLocalAddress() || address.isAnyLocalAddress()
				|| address.isMulticastAddress()) {
			return AddressType.FORBIDDEN;
		}
		return address instanceof Inet4Address ? typeOfIpv4(address) : typeOfIpv6(address);
	}

	private static AddressType typeOfIpv4(InetAddress address) {
		byte[] bytes = address.getAddress();
		int first = bytes[0] & 0xff;
		int second = bytes[1] & 0xff;
		if (first == 0 || first >= 240 || startsWith(bytes, 192, 0, 0)) {
			return AddressType.FORBIDDEN;
		}
		boolean carrierNat = first == 100 && (second & 0xc0) == 64;
		boolean benchmarking = first == 198 && (second & 0xfe) == 18;
		return address.isLoopbackAddress() || address.isSiteLocalAddress() || carrierNat || benchmarking
				? AddressType.INTERNAL : AddressType.PUBLIC;
	}

	private static AddressType typeOfIpv6(InetAddress address) {
		byte[] bytes = address.getAddress();
		boolean uniqueLocal = (bytes[0] & 0xfe) == 0xfc;
		if (address.isLoopbackAddress() || address.isSiteLocalAddress() || uniqueLocal) {
			return AddressType.INTERNAL;
		}
		// IPv6 forms that carry an IPv4 address are judged by that address. Java itself already
		// turns the IPv4-mapped form (::ffff:a.b.c.d) into an IPv4 address.
		boolean nat64 = startsWith(bytes, 0, 0x64, 0xff, 0x9b, 0, 0, 0, 0, 0, 0, 0, 0);
		boolean ipv4Compatible = startsWith(bytes, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
		boolean ipv4Translated = startsWith(bytes, 0, 0, 0, 0, 0, 0, 0, 0, 0xff, 0xff, 0, 0);
		if (nat64 || ipv4Compatible || ipv4Translated) {
			return typeOf(address(Arrays.copyOfRange(bytes, 12, 16)));
		}
		boolean sixToFour = startsWith(bytes, 0x20, 0x02);
		if (sixToFour) {
			return typeOf(address(Arrays.copyOfRange(bytes, 2, 6)));
		}
		boolean teredo = startsWith(bytes, 0x20, 0x01, 0, 0);
		boolean localNat64 = startsWith(bytes, 0, 0x64, 0xff, 0x9b, 0, 1);
		return teredo || localNat64 ? AddressType.FORBIDDEN : AddressType.PUBLIC;
	}

	private static boolean startsWith(byte[] bytes, int... prefix) {
		for (int i = 0; i < prefix.length; i++) {
			if ((bytes[i] & 0xff) != prefix[i]) {
				return false;
			}
		}
		return true;
	}

	private static InetAddress address(byte[] bytes) {
		try {
			return InetAddress.getByAddress(bytes);
		}
		catch (UnknownHostException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static InetAddress address(String literal) {
		try {
			return InetAddress.getByName(literal);
		}
		catch (UnknownHostException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
