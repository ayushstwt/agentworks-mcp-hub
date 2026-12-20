package com.ayushstwt.mcphub.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;

/** The responses are covered by the integration test. */
class AdminKeyAuthenticationFilterTest {

	private static final String KEY = "dummy-admin-key-for-tests-0123456789";

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	@Test
	void rightKeyAuthenticatesTheAdminWithoutKeepingTheKey() throws Exception {
		Authentication authentication = authenticate(KEY, KEY);

		assertThat(authentication.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_ADMIN");
		assertThat(authentication.toString()).doesNotContain(KEY);
	}

	@Test
	void missingAndWrongKeysDoNotAuthenticate() throws Exception {
		assertThat(authenticate(KEY, null)).isNull();
		assertThat(authenticate(KEY, "")).isNull();
		assertThat(authenticate(KEY, KEY + "x")).isNull();
		assertThat(authenticate(KEY, KEY.substring(1))).isNull();
	}

	@Test
	void nobodyIsAuthenticatedWithoutAConfiguredKey() throws Exception {
		assertThat(authenticate("", "")).isNull();
		assertThat(authenticate(null, "null")).isNull();
	}

	private static Authentication authenticate(String configured, String provided) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest();
		if (provided != null) {
			request.addHeader("X-Admin-Key", provided);
		}
		Authentication[] seen = new Authentication[1];
		FilterChain chain = (req, res) -> seen[0] = SecurityContextHolder.getContext().getAuthentication();
		new AdminKeyAuthenticationFilter(configured).doFilter(request, new MockHttpServletResponse(), chain);
		return seen[0];
	}

}
