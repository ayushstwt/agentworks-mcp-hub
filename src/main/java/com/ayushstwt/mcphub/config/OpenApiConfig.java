package com.ayushstwt.mcphub.config;

import com.ayushstwt.mcphub.security.AdminKeyAuthenticationFilter;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;

import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@OpenAPIDefinition(
		info = @Info(title = "AgentWorks MCP Hub API", version = "v1",
				description = "Registers MCP servers, lists the tools they offer, runs agents that use them, "
						+ "and reports numbers about the runs."),
		security = @SecurityRequirement(name = OpenApiConfig.ADMIN_KEY))
@SecurityScheme(name = OpenApiConfig.ADMIN_KEY, type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.HEADER,
		paramName = AdminKeyAuthenticationFilter.HEADER)
public class OpenApiConfig {

	static final String ADMIN_KEY = "adminKey";

}
