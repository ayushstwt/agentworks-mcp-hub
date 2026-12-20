package com.ayushstwt.mcphub.run;

import java.util.ArrayList;
import java.util.List;

import com.ayushstwt.mcphub.config.McpHubProperties;
import com.ayushstwt.mcphub.repository.McpServerRepository;
import com.ayushstwt.mcphub.security.SecretCipher;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Makes redactors that know all secrets of the hub. */
@Component
public class RedactorFactory {

	private final McpHubProperties properties;

	private final McpServerRepository servers;

	private final SecretCipher cipher;

	private final String providerKey;

	public RedactorFactory(McpHubProperties properties, McpServerRepository servers, SecretCipher cipher,
			@Value("${spring.ai.openai.api-key:}") String providerKey) {
		this.properties = properties;
		this.servers = servers;
		this.cipher = cipher;
		this.providerKey = providerKey;
	}

	public Redactor create() {
		List<String> secrets = new ArrayList<>();
		secrets.add(properties.adminApiKey());
		secrets.add(properties.secretKey());
		secrets.add(providerKey);
		for (String encrypted : servers.findEncryptedSecrets()) {
			try {
				secrets.add(cipher.decrypt(encrypted));
			}
			catch (IllegalStateException ex) {
				// Cannot be read, so it is not used either.
			}
		}
		return new Redactor(secrets);
	}

}
