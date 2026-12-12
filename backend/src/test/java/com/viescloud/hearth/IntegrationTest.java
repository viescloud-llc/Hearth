package com.viescloud.hearth;

import java.util.Map;

import com.viescloud.hearth.identity.AttemptLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Base for tests that drive the running application over HTTP. Every test starts from an empty,
 * not-yet-set-up instance.
 */
@Import({ TestcontainersConfiguration.class, RecordedEvents.class })
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "hearth.setup-code=TEST-SETUP-CODE")
public abstract class IntegrationTest {

	public static final String SETUP_CODE = "TEST-SETUP-CODE";

	public static final String PASSWORD = "correct horse battery";

	@LocalServerPort
	protected int port;

	@Autowired
	protected JdbcTemplate jdbc;

	@Autowired
	protected AttemptLimiter limiter;

	@Autowired
	protected RecordedEvents events;

	@BeforeEach
	void emptyInstance() {
		this.jdbc.execute("truncate app_user, instance_setting, spring_session, household, connection, share, view, audit_entry cascade");
		this.limiter.reset();
		this.events.clear();
	}

	/** A new browser with no cookies. */
	protected TestApi browser() {
		return new TestApi(this.port);
	}

	protected static Map<String, Object> account(String username) {
		return Map.of("username", username, "displayName", username, "password", PASSWORD);
	}

	/** Completes the first-run wizard and returns the browser signed in as the instance admin. */
	protected TestApi setUpInstance() {
		TestApi admin = browser();
		assertThat(admin.post("/api/setup", Map.of("setupCode", SETUP_CODE, "account", account("admin"))).status())
			.isEqualTo(201);
		return admin;
	}

	/** Has the admin create a user and returns a browser signed in as that user. */
	protected TestApi createUserAndSignIn(TestApi admin, String username) {
		assertThat(admin.post("/api/admin/users", account(username)).status()).isEqualTo(201);
		return signIn(username, PASSWORD);
	}

	protected static String id(TestApi browser) {
		return (String) browser.get("/api/auth/me").get("id");
	}

	protected TestApi signIn(String username, String password) {
		TestApi browser = browser();
		assertThat(browser.post("/api/auth/login", Map.of("username", username, "password", password)).status())
			.isEqualTo(200);
		return browser;
	}

}
