package com.ayushstwt.mcphub.security;

/** Encrypts credentials before they are stored. */
public interface SecretCipher {

	String encrypt(String plainText);

	/** @throws IllegalStateException if the value was changed or was encrypted with another key */
	String decrypt(String cipherText);

}
