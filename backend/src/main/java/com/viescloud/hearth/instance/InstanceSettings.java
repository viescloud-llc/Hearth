package com.viescloud.hearth.instance;

import java.net.URI;
import java.util.Optional;

import com.viescloud.hearth.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Instance-wide settings, stored one row per setting. */
@Service
public class InstanceSettings {

	private static final String BASE_URL = "base-url";

	private static final String GOOGLE_CLIENT_ID = "google-client-id";

	private static final String GOOGLE_CLIENT_SECRET = "google-client-secret";

	private static final String REGISTRATION_ENABLED = "registration-enabled";

	private final JdbcTemplate jdbc;

	private final String initialBaseUrl;

	private final SecretCipher cipher;

	InstanceSettings(JdbcTemplate jdbc, SecretCipher cipher, @Value("${hearth.base-url:}") String initialBaseUrl) {
		this.jdbc = jdbc;
		this.cipher = cipher;
		this.initialBaseUrl = initialBaseUrl.isBlank() ? null : normaliseBaseUrl(initialBaseUrl);
	}

	/** The authoritative public address of this instance, without a trailing slash. */
	public Optional<String> baseUrl() {
		return get(BASE_URL).or(() -> Optional.ofNullable(this.initialBaseUrl));
	}

	public Optional<String> googleClientId() {
		return get(GOOGLE_CLIENT_ID);
	}

	public Optional<String> googleClientSecret() {
		return get(GOOGLE_CLIENT_SECRET).map(this.cipher::decrypt);
	}

	/** Whether everything needed to connect Google accounts has been entered. */
	public boolean googleConfigured() {
		return baseUrl().isPresent() && googleClientId().isPresent() && get(GOOGLE_CLIENT_SECRET).isPresent();
	}

	/** Secrets saved before encryption was introduced are encrypted in place. */
	@EventListener(ApplicationReadyEvent.class)
	@Transactional
	void encryptLegacySecret() {
		get(GOOGLE_CLIENT_SECRET).filter(stored -> !this.cipher.isEncrypted(stored))
			.ifPresent(plain -> set(GOOGLE_CLIENT_SECRET, this.cipher.encrypt(plain)));
	}

	public boolean registrationEnabled() {
		return get(REGISTRATION_ENABLED).map(Boolean::parseBoolean).orElse(false);
	}

	@Transactional
	void setBaseUrl(String baseUrl) {
		set(BASE_URL, isBlank(baseUrl) ? null : normaliseBaseUrl(baseUrl));
	}

	@Transactional
	void setGoogleClientId(String clientId) {
		set(GOOGLE_CLIENT_ID, isBlank(clientId) ? null : clientId.strip());
	}

	@Transactional
	void setGoogleClientSecret(String clientSecret) {
		set(GOOGLE_CLIENT_SECRET, isBlank(clientSecret) ? null : this.cipher.encrypt(clientSecret.strip()));
	}

	@Transactional
	void setRegistrationEnabled(boolean enabled) {
		set(REGISTRATION_ENABLED, Boolean.toString(enabled));
	}

	/** Accepts only a scheme, host and optional port: {@code https://hearth.example.org}. */
	static String normaliseBaseUrl(String value) {
		try {
			URI uri = URI.create(value.strip());
			boolean web = "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
			boolean bare = (uri.getPath() == null || uri.getPath().isEmpty() || uri.getPath().equals("/"))
					&& uri.getQuery() == null && uri.getFragment() == null && uri.getUserInfo() == null;
			if (web && bare && uri.getHost() != null) {
				return uri.getScheme() + "://" + uri.getHost() + ((uri.getPort() == -1) ? "" : ":" + uri.getPort());
			}
		}
		catch (IllegalArgumentException ex) {
			// Reported below.
		}
		throw ApiException.badRequest("invalid-base-url",
				"The base URL must look like https://hearth.example.org, with nothing after the address.");
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	private Optional<String> get(String key) {
		return this.jdbc.queryForList("select value from instance_setting where key = ?", String.class, key)
			.stream()
			.filter(value -> value != null)
			.findFirst();
	}

	private void set(String key, String value) {
		if (value == null) {
			this.jdbc.update("delete from instance_setting where key = ?", key);
			return;
		}
		this.jdbc.update("""
				insert into instance_setting (key, value, updated_at) values (?, ?, now())
				on conflict (key) do update set value = excluded.value, updated_at = excluded.updated_at
				""", key, value);
	}

}
