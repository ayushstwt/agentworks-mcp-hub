package com.ayushstwt.mcphub.security;

import java.util.Base64;

import com.ayushstwt.mcphub.config.McpHubProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class AesGcmSecretCipherTest {

	private static final String PLAIN = "Bearer dummy-token-12345 \u00e9";

	private final AesGcmSecretCipher cipher = cipher("0123456789abcdef0123456789abcdef");

	@Test
	void roundTrip() {
		String encrypted = cipher.encrypt(PLAIN);

		assertThat(encrypted).startsWith("v1:").doesNotContain("dummy-token");
		assertThat(cipher.decrypt(encrypted)).isEqualTo(PLAIN);
	}

	@Test
	void usesANewIvForEveryValue() {
		assertThat(cipher.encrypt(PLAIN)).isNotEqualTo(cipher.encrypt(PLAIN));
	}

	@Test
	void detectsAChangeInAnyByte() {
		byte[] stored = Base64.getDecoder().decode(cipher.encrypt(PLAIN).substring(3));
		for (int i = 0; i < stored.length; i++) {
			byte[] changed = stored.clone();
			changed[i] ^= 1;
			assertUnreadable(cipher, "v1:" + Base64.getEncoder().encodeToString(changed));
		}
	}

	@Test
	void rejectsOtherKeysAndFormats() {
		assertUnreadable(cipher("another-key-that-is-32-bytes-lon"), cipher.encrypt(PLAIN));
		assertUnreadable(cipher, "v1:AAAA");
		assertUnreadable(cipher, "v1:***");
		assertUnreadable(cipher, PLAIN);
	}

	private static void assertUnreadable(AesGcmSecretCipher cipher, String stored) {
		assertThatIllegalStateException().isThrownBy(() -> cipher.decrypt(stored))
			.withMessage("Secret could not be decrypted")
			.withNoCause();
	}

	private static AesGcmSecretCipher cipher(String key) {
		return new AesGcmSecretCipher(new McpHubProperties("", Base64.getEncoder().encodeToString(key.getBytes()),
				null, null, null, null, null, null, null));
	}

}
