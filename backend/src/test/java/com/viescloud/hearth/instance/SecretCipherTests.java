package com.viescloud.hearth.instance;

import java.util.Base64;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretCipherTests {

	private static String key(int fill) {
		byte[] bytes = new byte[32];
		java.util.Arrays.fill(bytes, (byte) fill);
		return Base64.getEncoder().encodeToString(bytes);
	}

	@Test
	void whatIsEncryptedCanBeReadBackAndLooksDifferentEveryTime() {
		SecretCipher cipher = new SecretCipher(key(1));
		String first = cipher.encrypt("refresh-token");
		String second = cipher.encrypt("refresh-token");
		assertThat(first).startsWith("v1:").doesNotContain("refresh").isNotEqualTo(second);
		assertThat(cipher.decrypt(first)).isEqualTo("refresh-token");
		assertThat(cipher.decrypt(second)).isEqualTo("refresh-token");
		assertThat(cipher.isEncrypted(first)).isTrue();
		assertThat(cipher.isEncrypted("plain")).isFalse();
	}

	@Test
	void anotherKeyOrAnAlteredValueIsRejected() {
		String sealed = new SecretCipher(key(1)).encrypt("refresh-token");
		assertThatThrownBy(() -> new SecretCipher(key(2)).decrypt(sealed)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("HEARTH_ENCRYPTION_KEY");
		String altered = sealed.substring(0, sealed.length() - 4) + (sealed.endsWith("AAAA") ? "BBBB" : "AAAA");
		assertThatThrownBy(() -> new SecretCipher(key(1)).decrypt(altered)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void aMissingOrMalformedKeyStopsStartupWithInstructions() {
		for (String bad : new String[] { "", "   ", "not base64!", Base64.getEncoder().encodeToString(new byte[16]),
				"{{ secrets.HEARTH_ENCRYPTION_KEY }}" }) {
			assertThatThrownBy(() -> new SecretCipher(bad)).as(bad)
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("openssl rand -base64 32");
		}
	}

}
