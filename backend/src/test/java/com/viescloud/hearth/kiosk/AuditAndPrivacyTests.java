package com.viescloud.hearth.kiosk;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.viescloud.hearth.TestApi;
import com.viescloud.hearth.TestApi.Response;
import com.viescloud.hearth.calendar.GoogleIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The audit log, and the review that nothing unshared can be read by any role: instance admin,
 * household owner, maintainer, member, or a kiosk, identified or not.
 */
class AuditAndPrivacyTests extends GoogleIntegrationTest {

	static final String DECEMBER = "?from=2026-11-30T23:00:00Z&to=2026-12-31T23:00:00Z";

	/** A marker that must never reach anyone but Mia: it is in her unshared calendar. */
	static final String SECRET = "Mia's secret appointment";

	TestApi mia;

	TestApi noah;

	String home;

	/** Olivia's calendar, shared with Home for changing. */
	String shared;

	String oliviaProfile;

	String maxProfile;

	String miaConnection;

	String miaPrivate;

	@BeforeEach
	void household() {
		this.mia = createUserAndSignIn(this.admin, "mia");
		this.noah = createUserAndSignIn(this.admin, "noah");
		// Home: Olivia owns it, Max is a maintainer, Mia and Noah are members.
		this.home = (String) this.olivia.post("/api/households", Map.of("name", "Home")).get("id");
		this.maxProfile = (String) this.olivia.post("/api/households/" + this.home + "/members", Map.of("username", "max"))
			.get("id");
		this.olivia.put("/api/households/" + this.home + "/profiles/" + this.maxProfile + "/role",
				Map.of("role", "MAINTAINER"));
		this.olivia.post("/api/households/" + this.home + "/members", Map.of("username", "mia"));
		this.olivia.post("/api/households/" + this.home + "/members", Map.of("username", "noah"));
		this.oliviaProfile = (String) this.olivia.get("/api/households/" + this.home).get("profileId");

		familyCalendar();
		this.shared = (String) refresh(this.olivia, connect(this.olivia, "olivia@example.org", null)).get(0).get("id");
		this.olivia.put("/api/calendars/" + this.shared + "/shares/" + this.home, Map.of("permission", "WRITE"));

		google.calendar("mia@example.org", "mia@example.org", "Mia private", "owner", true);
		google.event("mia@example.org", Map.of("id", "secret", "summary", SECRET, "start", Map.of("date", "2026-12-12"),
				"end", Map.of("date", "2026-12-13")));
		this.miaConnection = connect(this.mia, "mia@example.org", null);
		this.miaPrivate = (String) refresh(this.mia, this.miaConnection).get(0).get("id");
	}

	private TestApi kiosk(String permission) {
		String token = (String) this.olivia
			.post("/api/households/" + this.home + "/kiosk-links", Map.of("name", "Kitchen", "permission", permission))
			.get("token");
		TestApi device = browser();
		assertThat(device.post("/api/kiosk/pair", Map.of("token", token)).status()).isEqualTo(200);
		return device;
	}

	private static Response identify(TestApi kiosk, String profileId, String pin, boolean unlock) {
		Map<String, Object> body = new HashMap<>();
		body.put("profileId", profileId);
		body.put("pin", pin);
		body.put("unlock", unlock);
		return kiosk.post("/api/kiosk/acting", body);
	}

	private static Map<String, Object> timed(String summary) {
		return new HashMap<>(Map.of("summary", summary, "allDay", false, "start", "2026-12-16T18:00", "end",
				"2026-12-16T19:00", "timeZone", "Europe/Paris"));
	}

	private static List<String> audit(TestApi browser) {
		Response response = browser.get("/api/audit");
		assertThat(response.status()).isEqualTo(200);
		return response.jsonList()
			.stream()
			.map(entry -> entry.get("action") + " \"" + entry.get("summary") + "\" in " + entry.get("calendarName")
					+ " by " + entry.get("actorName") + (Boolean.TRUE.equals(entry.get("onKiosk")) ? " on a kiosk" : ""))
			.toList();
	}

	// ---- Audit log

	@Test
	void changesMadeByOthersAndOnKiosksAreRecordedForWhoeverManagesTheCalendar() {
		// Olivia changing her own calendar is not something to attribute.
		this.olivia.post("/api/calendars/" + this.shared + "/events", timed("Olivia's own"));
		assertThat(audit(this.olivia)).isEmpty();

		// Noah, a member, changes it through the share; Google will show Olivia as the author.
		Response created = this.noah.post("/api/calendars/" + this.shared + "/events", timed("Noah's addition"));
		this.noah.put("/api/calendars/" + this.shared + "/events/" + created.get("id"), timed("Noah's change"));
		this.noah.delete("/api/calendars/" + this.shared + "/events/swimming_20261222T160000Z?scope=ALL");

		// On the kitchen screen, identified as Max.
		TestApi kiosk = kiosk("WRITE");
		identify(kiosk, this.maxProfile, null, false);
		kiosk.put("/api/kiosk/calendars/" + this.shared + "/events/dentist", timed("Dentist (via kiosk)"));

		assertThat(audit(this.olivia)).containsExactly(
				"UPDATED \"Dentist (via kiosk)\" in Olivia by max on a kiosk",
				"DELETED_ALL \"Swimming\" in Olivia by noah", "UPDATED \"Noah's change\" in Olivia by noah",
				"CREATED \"Noah's addition\" in Olivia by noah");

		// Max manages the household, so he sees what was done on its kiosks, but not other changes to
		// Olivia's calendar. Members and outsiders see nothing.
		assertThat(audit(this.max)).containsExactly("UPDATED \"Dentist (via kiosk)\" in Olivia by max on a kiosk");
		assertThat(audit(this.noah)).isEmpty();
		assertThat(audit(this.mia)).isEmpty();
		assertThat(audit(this.admin)).isEmpty();
		assertThat(browser().get("/api/audit").status()).isEqualTo(401);
	}

	@Test
	void theRecordSurvivesRenamesAndRemovals() {
		this.noah.post("/api/calendars/" + this.shared + "/events", timed("Noah's addition"));
		String noahProfile = (String) this.noah.get("/api/households/" + this.home).get("profileId");
		this.noah.delete("/api/households/" + this.home + "/profiles/" + noahProfile);
		this.olivia.delete("/api/calendars/" + this.shared + "/shares/" + this.home);
		assertThat(audit(this.olivia)).containsExactly("CREATED \"Noah's addition\" in Olivia by noah");
	}

	// ---- Review: nothing unshared is readable by any role

	/** Every way of reading calendar data, per kind of caller. */
	private static final List<String> USER_READS = List.of("/api/views/personal", "/api/views/personal/events" + DECEMBER,
			"/api/households/{home}/view", "/api/households/{home}/view/events" + DECEMBER,
			"/api/households/{home}/calendars", "/api/households/{home}", "/api/connections",
			"/api/connections/{connection}/calendars", "/api/audit", "/api/notifications", "/api/households",
			"/api/household-search?name=Home", "/api/admin/users", "/api/admin/settings",
			"/api/households/{home}/kiosk-links", "/api/households/{home}/join-requests");

	private static final List<String> KIOSK_READS = List.of("/api/kiosk/state", "/api/kiosk/view",
			"/api/kiosk/events" + DECEMBER, "/api/kiosk/profiles");

	private void assertNothingOfMiasIsVisible(String who, TestApi browser, List<String> paths) {
		for (String path : paths) {
			Response response = browser.get(path.replace("{home}", this.home).replace("{connection}", this.miaConnection));
			assertThat(response.body()).as(who + " reading " + path)
				.doesNotContain(SECRET)
				.doesNotContain("Mia private")
				.doesNotContain("mia@example.org")
				.doesNotContain(this.miaPrivate);
		}
	}

	@Test
	void noRoleCanReadACalendarThatIsNotShared() {
		// Each of them also explicitly asks to see it in their views, which must change nothing.
		Map<String, TestApi> roles = Map.of("instance admin", this.admin, "household owner", this.olivia, "maintainer",
				this.max, "member", this.noah);
		roles.forEach((who, browser) -> {
			browser.put("/api/views/personal", Map.of("shown", Map.of(this.miaPrivate, true)));
			browser.put("/api/households/" + this.home + "/view", Map.of("shown", Map.of(this.miaPrivate, true)));
			browser.put("/api/households/" + this.home + "/view", Map.of("defaultCalendarId", this.miaPrivate));
			assertNothingOfMiasIsVisible(who, browser, USER_READS);

			// Nor can they act on it: to them it does not exist.
			assertThat(browser.post("/api/calendars/" + this.miaPrivate + "/events", timed("x")).status()).as(who)
				.isEqualTo(404);
			assertThat(browser.put("/api/calendars/" + this.miaPrivate + "/events/secret", timed("x")).status()).as(who)
				.isEqualTo(404);
			assertThat(browser.delete("/api/calendars/" + this.miaPrivate + "/events/secret").status()).as(who)
				.isEqualTo(404);
			assertThat(browser.put("/api/calendars/" + this.miaPrivate + "/shares/" + this.home, Map.of("permission", "READ"))
				.status()).as(who).isEqualTo(404);
			assertThat(browser.post("/api/connections/" + this.miaConnection + "/refresh", null).status()).as(who)
				.isEqualTo(404);
			assertThat(browser.delete("/api/connections/" + this.miaConnection).status()).as(who).isEqualTo(404);
		});
		assertThat(google.writes).isEmpty();

		// Mia herself still sees it, so the checks above are not passing for want of data.
		assertThat(this.mia.get("/api/views/personal/events" + DECEMBER).body()).contains(SECRET);
	}

	@Test
	void noKioskCanReadACalendarThatIsNotSharedWhoeverIsIdentified() {
		TestApi kiosk = kiosk("WRITE");
		assertNothingOfMiasIsVisible("kiosk, nobody identified", kiosk, KIOSK_READS);

		// The owner identified: attribution gives no access to anything unshared, hers or anyone's.
		identify(kiosk, this.oliviaProfile, null, false);
		assertNothingOfMiasIsVisible("kiosk, owner identified", kiosk, KIOSK_READS);

		// The maintainer unlocked: he sees his own calendars, still not Mia's.
		this.max.put("/api/households/" + this.home + "/profiles/" + this.maxProfile + "/pin", Map.of("pin", "2468"));
		this.max.put("/api/households/" + this.home + "/profiles/" + this.maxProfile + "/kiosk-unlock",
				Map.of("enabled", true));
		assertThat(identify(kiosk, this.maxProfile, "2468", true).status()).isEqualTo(200);
		assertNothingOfMiasIsVisible("kiosk, maintainer unlocked", kiosk, KIOSK_READS);
		assertThat(kiosk.post("/api/kiosk/calendars/" + this.miaPrivate + "/events", timed("x")).status()).isEqualTo(404);
		assertThat(kiosk.delete("/api/kiosk/calendars/" + this.miaPrivate + "/events/secret").status()).isEqualTo(404);

		// A kiosk reads nothing through the API meant for signed-in users.
		for (String path : USER_READS) {
			assertThat(kiosk.get(path.replace("{home}", this.home).replace("{connection}", this.miaConnection)).status())
				.as(path)
				.isEqualTo(401);
		}
		assertThat(google.writes).isEmpty();
	}

	@Test
	void sharingForViewingExposesEventsButNoCredentialsOrAccountDetails() {
		this.mia.put("/api/calendars/" + this.miaPrivate + "/shares/" + this.home, Map.of("permission", "READ"));
		Response events = this.noah.get("/api/households/" + this.home + "/view/events" + DECEMBER);
		assertThat(events.body()).contains(SECRET);
		// The household learns the calendar and its events, not which Google account it comes from.
		for (String path : USER_READS) {
			Response response = this.noah.get(path.replace("{home}", this.home).replace("{connection}", this.miaConnection));
			assertThat(response.body()).as(path).doesNotContain("mia@example.org").doesNotContain("refresh:");
		}
		// Unsharing closes it again at once.
		this.mia.delete("/api/calendars/" + this.miaPrivate + "/shares/" + this.home);
		assertNothingOfMiasIsVisible("member after unsharing", this.noah, USER_READS);
	}

	// ---- Review: links, sessions and PINs

	@Test
	void unlockingEndsAtOnceWhenItsOwnerWithdrawsIt() {
		this.mia.put("/api/calendars/" + this.miaPrivate + "/shares/" + this.home, Map.of("permission", "READ"));
		this.mia.delete("/api/calendars/" + this.miaPrivate + "/shares/" + this.home);
		String miaProfile = (String) this.mia.get("/api/households/" + this.home).get("profileId");
		this.mia.put("/api/households/" + this.home + "/profiles/" + miaProfile + "/pin", Map.of("pin", "1357"));
		this.mia.put("/api/households/" + this.home + "/profiles/" + miaProfile + "/kiosk-unlock", Map.of("enabled", true));
		TestApi kiosk = kiosk("READ");
		identify(kiosk, miaProfile, "1357", true);
		assertThat(kiosk.get("/api/kiosk/events" + DECEMBER).body()).contains(SECRET);

		// She switches the permission off from her phone while the screen is still unlocked.
		this.mia.put("/api/households/" + this.home + "/profiles/" + miaProfile + "/kiosk-unlock", Map.of("enabled", false));
		assertThat(kiosk.get("/api/kiosk/events" + DECEMBER).body()).doesNotContain(SECRET);
		assertThat(kiosk.get("/api/kiosk/view").body()).doesNotContain("Mia private");

		// The same when she removes her PIN, or leaves the household.
		this.mia.put("/api/households/" + this.home + "/profiles/" + miaProfile + "/kiosk-unlock", Map.of("enabled", true));
		identify(kiosk, miaProfile, "1357", true);
		assertThat(kiosk.get("/api/kiosk/events" + DECEMBER).body()).contains(SECRET);
		this.mia.delete("/api/households/" + this.home + "/profiles/" + miaProfile + "/pin");
		assertThat(kiosk.get("/api/kiosk/events" + DECEMBER).body()).doesNotContain(SECRET);
	}

	@Test
	void cookiesAreProtectedAndResponsesCarryProtectiveHeaders() {
		// As the reverse proxy forwards an HTTPS request.
		TestApi viaProxy = browser();
		viaProxy.headers.put("X-Forwarded-Proto", "https");
		viaProxy.headers.put("X-Forwarded-Host", "hearth.example.org");
		viaProxy.headers.put("X-Forwarded-Port", "443");
		// Over HTTPS every cookie is marked Secure, the CSRF one included; this test client speaks plain
		// HTTP to the application and so would not send it back by itself.
		String csrf = viaProxy.get("/api/status").raw().headers().allValues("Set-Cookie").stream()
			.filter(cookie -> cookie.startsWith("XSRF-TOKEN="))
			.findFirst()
			.orElseThrow();
		assertThat(csrf).contains("Secure");
		String csrfToken = csrf.substring("XSRF-TOKEN=".length(), csrf.indexOf(';'));
		viaProxy.sendCsrfToken = false;
		viaProxy.headers.put("Cookie", "XSRF-TOKEN=" + csrfToken);
		viaProxy.headers.put("X-XSRF-TOKEN", csrfToken);
		Response login = viaProxy.post("/api/auth/login", Map.of("username", "olivia", "password", PASSWORD));
		assertThat(login.status()).as(login.body()).isEqualTo(200);
		String session = login.raw().headers().allValues("Set-Cookie").stream()
			.filter(cookie -> cookie.startsWith("HEARTH_SESSION="))
			.findFirst()
			.orElseThrow();
		assertThat(session).contains("HttpOnly").contains("Secure").containsIgnoringCase("SameSite=Lax");

		String token = (String) this.olivia
			.post("/api/households/" + this.home + "/kiosk-links", Map.of("name", "Kitchen", "permission", "READ"))
			.get("token");
		Response paired = viaProxy.post("/api/kiosk/pair", Map.of("token", token));
		String device = paired.raw().headers().allValues("Set-Cookie").stream()
			.filter(cookie -> cookie.startsWith("HEARTH_KIOSK="))
			.findFirst()
			.orElseThrow();
		assertThat(device).contains("HttpOnly").contains("Secure").contains("SameSite=Lax").contains("Path=/api/kiosk");
		// Neither secret is ever part of a response body.
		assertThat(paired.body()).doesNotContain(token);

		var headers = this.olivia.get("/api/households").raw().headers();
		assertThat(headers.firstValue("X-Content-Type-Options")).hasValue("nosniff");
		assertThat(headers.firstValue("X-Frame-Options")).hasValue("DENY");
		assertThat(headers.firstValue("Cache-Control")).hasValueSatisfying(value -> assertThat(value).contains("no-store"));
		assertThat(headers.firstValue("Referrer-Policy")).hasValue("no-referrer");
		assertThat(headers.firstValue("Content-Security-Policy")).hasValueSatisfying(
				policy -> assertThat(policy).contains("script-src 'self'").contains("frame-ancestors 'none'"));
		// The pages themselves carry them too, the kiosk link's landing page included.
		assertThat(browser().get("/k/some-token").raw().headers().firstValue("Referrer-Policy")).hasValue("no-referrer");
	}

}
