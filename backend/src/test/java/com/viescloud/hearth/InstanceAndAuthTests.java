package com.viescloud.hearth;

import java.util.Map;

import com.viescloud.hearth.TestApi.Response;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InstanceAndAuthTests extends IntegrationTest {

	private static Map<String, Object> login(String username, String password) {
		return Map.of("username", username, "password", password);
	}

	@Test
	void freshInstanceAsksForSetupAndTheWizardCreatesTheInstanceAdmin() {
		TestApi browser = browser();
		assertThat(browser.get("/api/status").get("setupRequired")).isEqualTo(true);
		assertThat(browser.get("/api/auth/me").status()).isEqualTo(401);

		Response wrongCode = browser.post("/api/setup", Map.of("setupCode", "nope", "account", account("admin")));
		assertThat(wrongCode.status()).isEqualTo(403);
		assertThat(wrongCode.get("code")).isEqualTo("wrong-setup-code");
		assertThat(browser.get("/api/status").get("setupRequired")).isEqualTo(true);

		// Typed by hand: case and separators do not matter.
		Response done = browser.post("/api/setup",
				Map.of("setupCode", "test setup-code", "account", account("Admin")));
		assertThat(done.status()).isEqualTo(201);
		assertThat(done.get("username")).isEqualTo("admin");
		assertThat(done.get("instanceAdmin")).isEqualTo(true);

		assertThat(browser.get("/api/status").get("setupRequired")).isEqualTo(false);
		assertThat(browser.get("/api/auth/me").get("username")).isEqualTo("admin");
		assertThat(browser.get("/api/admin/users").status()).isEqualTo(200);

		Response again = browser().post("/api/setup", Map.of("setupCode", SETUP_CODE, "account", account("other")));
		assertThat(again.status()).isEqualTo(409);
	}

	@Test
	void setupCodeGuessesAreLimited() {
		TestApi browser = browser();
		for (int i = 0; i < 5; i++) {
			assertThat(browser.post("/api/setup", Map.of("setupCode", "guess" + i, "account", account("admin")))
				.status()).isEqualTo(403);
		}
		Response blocked = browser.post("/api/setup", Map.of("setupCode", SETUP_CODE, "account", account("admin")));
		assertThat(blocked.status()).isEqualTo(429);
		assertThat(browser.get("/api/status").get("setupRequired")).isEqualTo(true);
	}

	@Test
	void setupRejectsWeakAccountDetails() {
		TestApi browser = browser();
		Response shortPassword = browser.post("/api/setup", Map.of("setupCode", SETUP_CODE, "account",
				Map.of("username", "admin", "password", "short")));
		assertThat(shortPassword.status()).isEqualTo(400);
		assertThat(shortPassword.get("field")).isEqualTo("account.password");
		Response badName = browser.post("/api/setup", Map.of("setupCode", SETUP_CODE, "account",
				Map.of("username", "a b", "password", PASSWORD)));
		assertThat(badName.status()).isEqualTo(400);
		Response tooLong = browser.post("/api/setup", Map.of("setupCode", SETUP_CODE, "account",
				Map.of("username", "admin", "password", "x".repeat(73))));
		assertThat(tooLong.status()).isEqualTo(400);
		assertThat(browser.get("/api/status").get("setupRequired")).isEqualTo(true);
	}

	@Test
	void loginAndLogout() {
		setUpInstance();
		TestApi browser = browser();
		Response wrong = browser.post("/api/auth/login", login("admin", "not the password"));
		assertThat(wrong.status()).isEqualTo(401);
		assertThat(wrong.get("code")).isEqualTo("bad-credentials");
		assertThat(browser.post("/api/auth/login", login("nobody", PASSWORD)).status()).isEqualTo(401);
		assertThat(browser.get("/api/auth/me").status()).isEqualTo(401);

		assertThat(browser.post("/api/auth/login", login("ADMIN", PASSWORD)).status()).isEqualTo(200);
		assertThat(browser.get("/api/auth/me").get("username")).isEqualTo("admin");
		assertThat(browser.cookie("HEARTH_SESSION")).hasValueSatisfying(cookie -> assertThat(cookie.isHttpOnly()).isTrue());
		assertThat(this.jdbc.queryForObject("select count(*) from spring_session where principal_name is not null",
				Integer.class))
			.isEqualTo(2);

		assertThat(browser.post("/api/auth/logout", null).status()).isEqualTo(204);
		assertThat(browser.get("/api/auth/me").status()).isEqualTo(401);
	}

	@Test
	void passwordsAreStoredHashed() {
		setUpInstance();
		String stored = this.jdbc.queryForObject("select password_hash from app_user", String.class);
		assertThat(stored).startsWith("{bcrypt}").doesNotContain(PASSWORD);
	}

	@Test
	void loginGuessesAreLimited() {
		setUpInstance();
		TestApi browser = browser();
		for (int i = 0; i < 5; i++) {
			assertThat(browser.post("/api/auth/login", login("admin", "guess" + i)).status()).isEqualTo(401);
		}
		Response blocked = browser.post("/api/auth/login", login("admin", PASSWORD));
		assertThat(blocked.status()).isEqualTo(429);
		assertThat(blocked.get("code")).isEqualTo("too-many-attempts");
	}

	@Test
	void changesWithoutTheCsrfTokenAreRefused() {
		setUpInstance();
		TestApi browser = browser();
		assertThat(browser.get("/api/status").status()).isEqualTo(200);
		assertThat(browser.cookie("XSRF-TOKEN")).isPresent();
		browser.sendCsrfToken = false;
		assertThat(browser.post("/api/auth/login", login("admin", PASSWORD)).status()).isEqualTo(403);
	}

	@Test
	void everythingElseNeedsASignIn() {
		setUpInstance();
		TestApi browser = browser();
		for (String path : new String[] { "/api/auth/me", "/api/admin/settings", "/api/admin/users",
				"/api/no-such-thing", "/actuator/env" }) {
			assertThat(browser.get(path).status()).as(path).isEqualTo(401);
		}
		assertThat(browser.put("/api/account/password", Map.of("currentPassword", "a", "newPassword", "b")).status())
			.isEqualTo(401);
	}

	@Test
	void registrationIsClosedUntilAnAdminOpensIt() {
		TestApi admin = setUpInstance();
		TestApi visitor = browser();
		assertThat(visitor.get("/api/status").get("registrationEnabled")).isEqualTo(false);
		Response closed = visitor.post("/api/auth/register", account("newcomer"));
		assertThat(closed.status()).isEqualTo(403);
		assertThat(closed.get("code")).isEqualTo("registration-closed");

		assertThat(admin.put("/api/admin/settings", Map.of("registrationEnabled", true)).status()).isEqualTo(200);
		assertThat(visitor.get("/api/status").get("registrationEnabled")).isEqualTo(true);

		Response registered = visitor.post("/api/auth/register", account("newcomer"));
		assertThat(registered.status()).isEqualTo(201);
		assertThat(registered.get("instanceAdmin")).isEqualTo(false);
		assertThat(visitor.get("/api/auth/me").get("username")).isEqualTo("newcomer");
		assertThat(visitor.get("/api/admin/users").status()).isEqualTo(403);
		assertThat(visitor.put("/api/admin/settings", Map.of("registrationEnabled", false)).status()).isEqualTo(403);

		assertThat(browser().post("/api/auth/register", account("NewComer")).status()).isEqualTo(409);
	}

	@Test
	void adminCreatesUsersAndResetsPasswords() {
		TestApi admin = setUpInstance();
		TestApi alex = createUserAndSignIn(admin, "alex");
		assertThat(admin.post("/api/admin/users", account("alex")).get("code")).isEqualTo("username-taken");
		assertThat(admin.get("/api/admin/users").jsonList()).extracting(user -> user.get("username"))
			.containsExactly("admin", "alex");
		assertThat(admin.get("/api/admin/users").body()).doesNotContain("password");

		String alexId = (String) alex.get("/api/auth/me").get("id");
		assertThat(admin.put("/api/admin/users/" + alexId + "/password", Map.of("newPassword", "short")).status())
			.isEqualTo(400);
		assertThat(admin.put("/api/admin/users/" + alexId + "/password", Map.of("newPassword", "a brand new one"))
			.status()).isEqualTo(204);

		// The reset signs the user out everywhere, and only the new password works.
		assertThat(alex.get("/api/auth/me").status()).isEqualTo(401);
		assertThat(browser().post("/api/auth/login", login("alex", PASSWORD)).status()).isEqualTo(401);
		signIn("alex", "a brand new one");
		assertThat(admin.get("/api/auth/me").status()).isEqualTo(200);
	}

	@Test
	void thereIsAlwaysAtLeastOneInstanceAdmin() {
		TestApi admin = setUpInstance();
		String adminId = (String) admin.get("/api/auth/me").get("id");
		TestApi alex = createUserAndSignIn(admin, "alex");
		String alexId = (String) alex.get("/api/auth/me").get("id");

		Response last = admin.put("/api/admin/users/" + adminId + "/instance-admin", Map.of("instanceAdmin", false));
		assertThat(last.status()).isEqualTo(409);
		assertThat(last.get("code")).isEqualTo("last-admin");

		assertThat(alex.get("/api/admin/users").status()).isEqualTo(403);
		assertThat(admin.put("/api/admin/users/" + alexId + "/instance-admin", Map.of("instanceAdmin", true))
			.get("instanceAdmin")).isEqualTo(true);
		// Takes effect at once, without signing in again.
		assertThat(alex.get("/api/admin/users").status()).isEqualTo(200);

		assertThat(alex.put("/api/admin/users/" + adminId + "/instance-admin", Map.of("instanceAdmin", false))
			.status()).isEqualTo(200);
		assertThat(admin.get("/api/admin/users").status()).isEqualTo(403);
		assertThat(alex.put("/api/admin/users/" + alexId + "/instance-admin", Map.of("instanceAdmin", false))
			.status()).isEqualTo(409);
	}

	@Test
	void changingOwnPasswordKeepsThisSessionAndEndsTheOthers() {
		TestApi admin = setUpInstance();
		TestApi laptop = createUserAndSignIn(admin, "alex");
		TestApi phone = signIn("alex", PASSWORD);

		Response wrong = laptop.put("/api/account/password",
				Map.of("currentPassword", "not it", "newPassword", "a brand new one"));
		assertThat(wrong.status()).isEqualTo(400);
		assertThat(wrong.get("code")).isEqualTo("wrong-password");
		assertThat(laptop
			.put("/api/account/password", Map.of("currentPassword", PASSWORD, "newPassword", "short"))
			.status()).isEqualTo(400);

		assertThat(laptop
			.put("/api/account/password", Map.of("currentPassword", PASSWORD, "newPassword", "a brand new one"))
			.status()).isEqualTo(204);
		assertThat(laptop.get("/api/auth/me").status()).isEqualTo(200);
		assertThat(phone.get("/api/auth/me").status()).isEqualTo(401);
		signIn("alex", "a brand new one");
	}

	@Test
	void instanceSettings() {
		TestApi admin = setUpInstance();
		Response initial = admin.get("/api/admin/settings");
		assertThat(initial.json()).containsEntry("baseUrl", null)
			.containsEntry("detectedBaseUrl", "http://localhost:" + this.port)
			.containsEntry("googleClientSecretSet", false)
			.containsEntry("registrationEnabled", false);

		for (String bad : new String[] { "hearth.example.org", "ftp://hearth.example.org",
				"https://hearth.example.org/path", "https://user@hearth.example.org" }) {
			Response rejected = admin.put("/api/admin/settings", Map.of("baseUrl", bad, "registrationEnabled", false));
			assertThat(rejected.status()).as(bad).isEqualTo(400);
			assertThat(rejected.get("code")).isEqualTo("invalid-base-url");
		}

		Response saved = admin.put("/api/admin/settings", Map.of("baseUrl", "https://hearth.example.org/",
				"googleClientId", "client-id", "googleClientSecret", "s3cret", "registrationEnabled", true));
		assertThat(saved.status()).isEqualTo(200);
		assertThat(saved.json()).containsEntry("baseUrl", "https://hearth.example.org")
			.containsEntry("googleClientId", "client-id")
			.containsEntry("googleClientSecretSet", true)
			.containsEntry("registrationEnabled", true);
		assertThat(saved.body()).doesNotContain("s3cret");

		// Leaving the secret out keeps it; an empty value clears it.
		Response kept = admin.put("/api/admin/settings", Map.of("baseUrl", "https://hearth.example.org",
				"googleClientId", "client-id", "registrationEnabled", true));
		assertThat(kept.get("googleClientSecretSet")).isEqualTo(true);
		Response cleared = admin.put("/api/admin/settings",
				Map.of("baseUrl", "", "googleClientId", "", "googleClientSecret", "", "registrationEnabled", false));
		assertThat(cleared.json()).containsEntry("baseUrl", null)
			.containsEntry("googleClientId", null)
			.containsEntry("googleClientSecretSet", false);
	}

}
