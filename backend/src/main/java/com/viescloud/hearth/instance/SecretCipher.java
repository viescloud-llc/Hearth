package com.viescloud.hearth.instance;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Encrypts secrets that must be stored in a recoverable form, such as provider tokens, with the key
 * supplied by the deployment. A copy of the database alone therefore does not expose them.
 */
@Component
public class SecretCipher {

	private static final String PREFIX = "v1:";

	private static final int NONCE_BYTES = 12;

	private static final int TAG_BITS = 128;

	private final SecretKeySpec key;

	private final SecureRandom random = new SecureRandom();

	SecretCipher(@Value("${hearth.encryption-key:}") String encodedKey) {
		this.key = new SecretKeySpec(decodeKey(encodedKey), "AES");
	}

	public String encrypt(String plain) {
		try {
			byte[] nonce = new byte[NONCE_BYTES];
			this.random.nextBytes(nonce);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, this.key, new GCMParameterSpec(TAG_BITS, nonce));
			byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
			ByteBuffer out = ByteBuffer.allocate(nonce.length + sealed.length).put(nonce).put(sealed);
			return PREFIX + Base64.getEncoder().encodeToString(out.array());
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Could not encrypt a secret", ex);
		}
	}

	public String decrypt(String stored) {
		if (!isEncrypted(stored)) {
			throw new IllegalArgumentException("Not a value encrypted by Hearth");
		}
		try {
			byte[] bytes = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, this.key, new GCMParameterSpec(TAG_BITS, bytes, 0, NONCE_BYTES));
			byte[] plain = cipher.doFinal(bytes, NONCE_BYTES, bytes.length - NONCE_BYTES);
			return new String(plain, StandardCharsets.UTF_8);
		}
		catch (GeneralSecurityException | IllegalArgumentException ex) {
			throw new IllegalStateException(
					"A stored secret could not be decrypted. Has HEARTH_ENCRYPTION_KEY changed since it was saved?", ex);
		}
	}

	public boolean isEncrypted(String stored) {
		return stored != null && stored.startsWith(PREFIX);
	}

	private static byte[] decodeKey(String encodedKey) {
		String problem = "HEARTH_ENCRYPTION_KEY must be set to 32 random bytes in base64, for example the output "
				+ "of `openssl rand -base64 32`. It protects stored account credentials; set it once and keep it.";
		if (encodedKey == null || encodedKey.isBlank()) {
			throw new IllegalStateException(problem);
		}
		try {
			byte[] key = Base64.getDecoder().decode(encodedKey.strip());
			if (key.length != 32) {
				throw new IllegalStateException(problem + " The value given decodes to " + key.length + " bytes.");
			}
			return key;
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException(problem + " The value given is not valid base64.", ex);
		}
	}

}
