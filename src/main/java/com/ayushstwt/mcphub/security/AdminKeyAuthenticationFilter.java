package com.ayushstwt.mcphub.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates the admin by the {@value #HEADER} header. A wrong key is treated exactly like a
 * missing one. Without a configured key nobody is authenticated.
 */
public class AdminKeyAuthenticationFilter extends OncePerRequestFilter {

	public static final String HEADER = "X-Admin-Key";

	private final byte[] expectedDigest;

	public AdminKeyAuthenticationFilter(String adminKey) {
		this.expectedDigest = adminKey == null || adminKey.isBlank() ? null : sha256(adminKey);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String provided = request.getHeader(HEADER);
		if (provided != null && matches(provided)) {
			SecurityContext context = SecurityContextHolder.createEmptyContext();
			context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("admin", null,
					AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
			SecurityContextHolder.setContext(context);
		}
		chain.doFilter(request, response);
	}

	/** Compares digests, so neither the content nor the length of the key affects the timing. */
	private boolean matches(String provided) {
		return expectedDigest != null && MessageDigest.isEqual(expectedDigest, sha256(provided));
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
