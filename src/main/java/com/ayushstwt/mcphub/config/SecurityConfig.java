package com.ayushstwt.mcphub.config;

import java.util.List;

import com.ayushstwt.mcphub.constants.ErrorMessages;
import com.ayushstwt.mcphub.security.AdminKeyAuthenticationFilter;
import com.ayushstwt.mcphub.security.ApiAccessDeniedHandler;
import com.ayushstwt.mcphub.security.ApiAuthenticationEntryPoint;
import com.ayushstwt.mcphub.security.ApiErrorWriter;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(McpHubProperties.class)
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, McpHubProperties properties,
			ApiAuthenticationEntryPoint entryPoint, ApiAccessDeniedHandler accessDeniedHandler) throws Exception {
		return http
			// No cookies or sessions are used, so there is nothing for CSRF to abuse.
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.httpBasic(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.requestCache(AbstractHttpConfigurer::disable)
			.cors(cors -> {
				if (properties.cors().allowedOrigins().isEmpty()) {
					cors.disable();
				}
				else {
					cors.configurationSource(corsSource(properties.cors().allowedOrigins()));
				}
			})
			.authorizeHttpRequests(requests -> {
				requests.requestMatchers(HttpMethod.GET, "/actuator/health").permitAll();
				if (properties.docs().isPublic()) {
					requests
						.requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml",
								"/swagger-ui.html", "/swagger-ui/**")
						.permitAll();
				}
				requests.requestMatchers("/api/**").hasRole("ADMIN").anyRequest().denyAll();
			})
			.exceptionHandling(
					errors -> errors.authenticationEntryPoint(entryPoint).accessDeniedHandler(accessDeniedHandler))
			.addFilterBefore(new AdminKeyAuthenticationFilter(properties.adminApiKey()),
					UsernamePasswordAuthenticationFilter.class)
			.build();
	}

	@Bean
	RequestRejectedHandler requestRejectedHandler(ApiErrorWriter errorWriter) {
		return (request, response, ex) -> errorWriter.write(request, response, ErrorMessages.E006);
	}

	private static UrlBasedCorsConfigurationSource corsSource(List<String> allowedOrigins) {
		CorsConfiguration cors = new CorsConfiguration();
		cors.setAllowedOrigins(allowedOrigins);
		cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
		cors.setAllowedHeaders(List.of(AdminKeyAuthenticationFilter.HEADER, HttpHeaders.CONTENT_TYPE));
		cors.setExposedHeaders(List.of(HttpHeaders.LOCATION));
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/api/**", cors);
		return source;
	}

}
