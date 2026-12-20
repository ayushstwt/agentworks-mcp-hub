package com.ayushstwt.mcphub.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.ayushstwt.mcphub.config.McpHubProperties;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

/** AES-256-GCM with a random IV per value. Stored form: {@code v1:base64(iv || ciphertext || tag)}. */
@Slf4j
@Component
public class AesGcmSecretCipher implements SecretCipher {

	private static final String ALGORITHM = "AES/GCM/NoPadding";

	private static final String PREFIX = "v1:";

	private static final int KEY_BYTES = 32;

	private static final int IV_BYTES = 12;

	private static final int TAG_BITS = 128;

	private final SecureRandom random = new SecureRandom();

	private final SecretKey key;

	public AesGcmSecretCipher(McpHubProperties properties) {
		byte[] bytes = decodeKey(properties.secretKey()).orElseGet(() -> {
			// Only reachable when the startup checks are switched off.
			log.warn("No valid secret key: using a temporary one, stored secrets will be unreadable after a restart");
			return randomBytes(KEY_BYTES);
		});
		this.key = new SecretKeySpec(bytes, "AES");
	}

	/** The key bytes, or empty if the value is not 32 bytes of base64. */
	public static Optional<byte[]> decodeKey(String base64) {
		if (base64 == null) {
			return Optional.empty();
		}
		try {
			byte[] bytes = Base64.getDecoder().decode(base64.trim());
			return bytes.length == KEY_BYTES ? Optional.of(bytes) : Optional.empty();
		}
		catch (IllegalArgumentException ex) {
			return Optional.empty();
		}
	}

	@Override
	public String encrypt(String plainText) {
		try {
			byte[] iv = randomBytes(IV_BYTES);
			Cipher cipher = Cipher.getInstance(ALGORITHM);
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
			byte[] encrypted = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
			byte[] stored = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
			return PREFIX + Base64.getEncoder().encodeToString(stored);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Secret could not be encrypted");
		}
	}

	@Override
	public String decrypt(String cipherText) {
		try {
			byte[] stored = cipherText.startsWith(PREFIX)
					? Base64.getDecoder().decode(cipherText.substring(PREFIX.length())) : new byte[0];
			if (stored.length <= IV_BYTES) {
				throw new GeneralSecurityException("Unknown format");
			}
			Cipher cipher = Cipher.getInstance(ALGORITHM);
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, stored, 0, IV_BYTES));
			return new String(cipher.doFinal(stored, IV_BYTES, stored.length - IV_BYTES), StandardCharsets.UTF_8);
		}
		catch (GeneralSecurityException | IllegalArgumentException ex) {
			throw new IllegalStateException("Secret could not be decrypted");
		}
	}

	private byte[] randomBytes(int length) {
		byte[] bytes = new byte[length];
		random.nextBytes(bytes);
		return bytes;
	}

}
