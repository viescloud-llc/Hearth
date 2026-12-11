package com.viescloud.hearth.instance;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

import com.viescloud.hearth.identity.Users;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * The one-time code that proves whoever completes the first-run wizard can read the server's log
 * (or its deployment settings), so a stranger reaching a fresh instance cannot claim it.
 */
@Component
class SetupCode {

	private static final Logger log = LoggerFactory.getLogger(SetupCode.class);

	private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

	private final Users users;

	private final boolean configured;

	private final String code;

	SetupCode(Users users, @Value("${hearth.setup-code:}") String configuredCode) {
		this.users = users;
		this.configured = !configuredCode.isBlank();
		this.code = this.configured ? configuredCode.strip() : generate();
	}

	@EventListener(ApplicationReadyEvent.class)
	void announce() {
		if (this.users.anyExist()) {
			return;
		}
		if (this.configured) {
			log.info("Hearth is not set up yet. Open the web page and use the setup code from HEARTH_SETUP_CODE.");
		}
		else {
			log.info("""

					============================================================
					 Hearth is not set up yet.
					 Open the web page and enter this setup code: {}
					============================================================
					""", this.code);
		}
	}

	boolean matches(String candidate) {
		if (candidate == null) {
			return false;
		}
		byte[] expected = normalise(this.code).getBytes(StandardCharsets.UTF_8);
		byte[] given = normalise(candidate).getBytes(StandardCharsets.UTF_8);
		return MessageDigest.isEqual(expected, given);
	}

	/** Codes are typed by hand, so case, spaces and dashes are ignored. */
	private static String normalise(String code) {
		return code.replaceAll("[\\s-]", "").toUpperCase();
	}

	private static String generate() {
		SecureRandom random = new SecureRandom();
		StringBuilder code = new StringBuilder();
		for (int i = 0; i < 12; i++) {
			if (i > 0 && i % 4 == 0) {
				code.append('-');
			}
			code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
		}
		return code.toString();
	}

}
