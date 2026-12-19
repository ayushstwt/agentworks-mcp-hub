package com.ayushstwt.mcphub;

import org.springframework.boot.SpringApplication;

public class TestMcpHubApplication {

	public static void main(String[] args) {
		SpringApplication.from(McpHubApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
