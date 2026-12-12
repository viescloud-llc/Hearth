package com.viescloud.hearth.kiosk;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.viescloud.hearth.TestApi;
import com.viescloud.hearth.TestApi.Response;
import com.viescloud.hearth.calendar.CalendarEditing.EventEdited;
import com.viescloud.hearth.calendar.GoogleIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class KioskIdentityTests extends GoogleIntegrationTest {

	static final String DECEMBER = "?from=2026-11-30T23:00:00Z&to=2026-12-31T23:00:00Z";

	String home;

	/** Olivia's calendar, shared with Home for changing. */
	String shared;

	/** Read-only at Google, shared with Home for viewing. */
	String school;

	/** Max's own calendar, shared with nobody. */
	String maxPrivate;

	String oliviaProfile;

	String maxProfile;

	/** A profile without a login. */
	String kid;

	@BeforeEach
	void household() {
		this.home = (String) this.olivia.post("/api/households", Map.of("name", "Home")).get("id");
		this.maxProfile = (String) this.olivia.post("/api/households/" + this.home + "/members", Map.of("username", "max"))
			.get("id");
		this.oliviaProfile = (String) this.olivia.get("/api/households/" + this.home).get("profileId");
		this.kid = (String) this.olivia.post("/api/households/" + this.home + "/profiles", Map.of("displayName", "Kid"))
			.get("id");

		familyCalendar();
		List<Map<String, Object>> calendars = refresh(this.olivia, connect(this.olivia, "olivia@example.org", null));
		this.shared = (String) calendars.get(0).get("id");
		this.school = (String) calendars.get(1).get("id");
		this.olivia.put("/api/calendars/" + this.shared + "/shares/" + this.home, Map.of("permission", "WRITE"));
		this.olivia.put("/api/calendars/" + this.school + "/shares/" + this.home, Map.of("permission", "READ"));

		google.calendar("max@example.org", "max@example.org", "Max private", "owner", true);
		google.event("max@example.org", Map.of("id", "surprise", "summary", "Buy Olivia's present", "start",
				Map.of("date", "2026-12-12"), "end", Map.of("date", "2026-12-13")));
		this.maxPrivate = (String) refresh(this.max, connect(this.max, "max@example.org", null)).get(0).get("id");
	}

	private String profile(String id, String rest) {
		return "/api/households/" + this.home + "/profiles/" + id + rest;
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

	private static List<Object> summaries(TestApi kiosk) {
		Response events = kiosk.get("/api/kiosk/events" + DECEMBER);
		assertThat(events.status()).as(events.body()).isEqualTo(200);
		return events.jsonList().stream().map(event -> event.get("summary")).distinct().toList();
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> acting(TestApi kiosk) {
		return (Map<String, Object>) kiosk.get("/api/kiosk/state").get("acting");
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> profileView(String id) {
		return ((List<Map<String, Object>>) this.olivia.get("/api/households/" + this.home).get("profiles")).stream()
			.filter(profile -> id.equals(profile.get("id")))
			.findFirst()
			.orElseThrow();
	}

	/** Max sets a PIN and allows it to unlock his own calendars on kiosks. */
	private void maxOptsIn() {
		assertThat(this.max.put(profile(this.maxProfile, "/pin"), Map.of("pin", "2468")).status()).isEqualTo(204);
		assertThat(this.max.put(profile(this.maxProfile, "/kiosk-unlock"), Map.of("enabled", true)).status())
			.isEqualTo(204);
	}

	// ---- PINs

	@Test
	void aPinIsSetFromAFullLoginByItsOwnerOrByAManagerForSomeoneWithoutALogin() {
		assertThat(profileView(this.maxProfile)).containsEntry("hasPin", false);
		for (String bad : List.of("123", "123456789", "12a4", "")) {
			assertThat(this.max.put(profile(this.maxProfile, "/pin"), Map.of("pin", bad)).status()).as(bad).isEqualTo(400);
		}
		assertThat(this.max.put(profile(this.maxProfile, "/pin"), Map.of("pin", "2468")).status()).isEqualTo(204);
		assertThat(profileView(this.maxProfile)).containsEntry("hasPin", true).containsEntry("pinLocked", false);
		assertThat(this.jdbc.queryForObject("select pin_hash from profile where pin_hash is not null", String.class))
			.startsWith("{bcrypt}")
			.doesNotContain("2468");

		// Not even the owner sets the PIN of someone who has their own login...
		assertThat(this.olivia.put(profile(this.maxProfile, "/pin"), Map.of("pin", "0000")).status()).isEqualTo(403);
		assertThat(this.olivia.delete(profile(this.maxProfile, "/pin")).status()).isEqualTo(403);
		// ...but owner and maintainers do for a profile without one; a member does not.
		assertThat(this.olivia.put(profile(this.kid, "/pin"), Map.of("pin", "1357")).status()).isEqualTo(204);
		assertThat(this.max.put(profile(this.kid, "/pin"), Map.of("pin", "0000")).status()).isEqualTo(403);
		assertThat(this.admin.put(profile(this.kid, "/pin"), Map.of("pin", "0000")).status()).isEqualTo(404);

		// Never from a kiosk: it has no login at all.
		TestApi kiosk = kiosk("WRITE");
		identify(kiosk, this.maxProfile, "2468", false);
		assertThat(kiosk.put(profile(this.maxProfile, "/pin"), Map.of("pin", "9999")).status()).isEqualTo(401);

		assertThat(this.max.delete(profile(this.maxProfile, "/pin")).status()).isEqualTo(204);
		assertThat(profileView(this.maxProfile)).containsEntry("hasPin", false);
	}

	@Test
	void unlockingOnKiosksIsEachPersonsOwnChoiceAndNeedsAPin() {
		assertThat(this.max.put(profile(this.maxProfile, "/kiosk-unlock"), Map.of("enabled", true)).get("code"))
			.isEqualTo("no-pin");
		this.max.put(profile(this.maxProfile, "/pin"), Map.of("pin", "2468"));
		assertThat(profileView(this.maxProfile)).containsEntry("kioskUnlock", false);
		// Nobody can switch it on for someone else.
		assertThat(this.olivia.put(profile(this.maxProfile, "/kiosk-unlock"), Map.of("enabled", true)).status())
			.isEqualTo(403);
		assertThat(this.olivia.put(profile(this.kid, "/kiosk-unlock"), Map.of("enabled", true)).status()).isEqualTo(403);
		assertThat(this.max.put(profile(this.maxProfile, "/kiosk-unlock"), Map.of("enabled", true)).status())
			.isEqualTo(204);
		assertThat(profileView(this.maxProfile)).containsEntry("kioskUnlock", true);
		// Removing the PIN removes the permission with it.
		this.max.delete(profile(this.maxProfile, "/pin"));
		assertThat(profileView(this.maxProfile)).containsEntry("kioskUnlock", false);
	}

	// ---- Who are you?

	@Test
	void theKioskOffersTheHouseholdsProfiles() {
		maxOptsIn();
		this.olivia.put(profile(this.kid, "/pin"), Map.of("pin", "1357"));
		TestApi kiosk = kiosk("WRITE");
		assertThat(kiosk.get("/api/kiosk/profiles").jsonList())
			.extracting(p -> p.get("displayName") + ":" + p.get("hasPin") + ":" + p.get("canUnlock"))
			// A profile without a login has no calendars of its own to unlock.
			.containsExactly("olivia:false:false", "max:true:true", "Kid:true:false");
		assertThat(kiosk.get("/api/kiosk/profiles").body()).doesNotContain("pin_hash").doesNotContain("bcrypt");
		assertThat(browser().get("/api/kiosk/profiles").status()).isEqualTo(401);
	}

	@Test
	void changesFromAKioskNeedSomeoneToSayWhoTheyAre() {
		TestApi kiosk = kiosk("WRITE");
		Response anonymous = kiosk.post("/api/kiosk/calendars/" + this.shared + "/events", timed("Anonymous"));
		assertThat(anonymous.status()).isEqualTo(403);
		assertThat(anonymous.get("code")).isEqualTo("who-are-you");
		assertThat(kiosk.put("/api/kiosk/calendars/" + this.shared + "/events/dentist", timed("x")).get("code"))
			.isEqualTo("who-are-you");
		assertThat(kiosk.delete("/api/kiosk/calendars/" + this.shared + "/events/dentist").status()).isEqualTo(403);
		assertThat(google.writes).isEmpty();

		// The kid has no PIN: picking the profile is enough.
		Response identified = identify(kiosk, this.kid, null, false);
		assertThat(identified.status()).isEqualTo(200);
		assertThat(identified.json()).containsEntry("displayName", "Kid").containsEntry("unlocked", false);
		assertThat(acting(kiosk)).containsEntry("profileId", this.kid);

		Response created = kiosk.post("/api/kiosk/calendars/" + this.shared + "/events", timed("Football practice"));
		assertThat(created.status()).as(created.body()).isEqualTo(201);
		assertThat(google.stored("olivia@example.org", (String) created.get("id")))
			.containsEntry("summary", "Football practice");
		assertThat(kiosk.put("/api/kiosk/calendars/" + this.shared + "/events/dentist", timed("Dentist (Kid)")).status())
			.isEqualTo(204);
		assertThat(kiosk.delete("/api/kiosk/calendars/" + this.shared + "/events/holiday").status()).isEqualTo(204);
		assertThat(summaries(kiosk)).contains("Football practice", "Dentist (Kid)").doesNotContain("Holiday");

		// Hearth records which profile on which screen made each change.
		assertThat(this.events.ofType(EventEdited.class))
			.extracting(edit -> edit.action() + ":" + edit.profileId() + ":" + (edit.deviceId() != null) + ":" + edit.userId())
			.containsExactly("CREATED:" + this.kid + ":true:null", "UPDATED:" + this.kid + ":true:null",
					"DELETED:" + this.kid + ":true:null");

		// A profile from another household cannot be picked.
		String elsewhere = (String) this.admin.post("/api/households", Map.of("name", "Elsewhere")).get("id");
		String stranger = (String) this.admin.get("/api/households/" + elsewhere).get("profileId");
		assertThat(identify(kiosk, stranger, null, false).status()).isEqualTo(404);
	}

	@Test
	void aProfileWithAPinNeedsItAndTheChangeIsRecordedAgainstTheUser() {
		this.max.put(profile(this.maxProfile, "/pin"), Map.of("pin", "2468"));
		TestApi kiosk = kiosk("WRITE");
		assertThat(identify(kiosk, this.maxProfile, null, false).get("code")).isEqualTo("wrong-pin");
		assertThat(identify(kiosk, this.maxProfile, "1111", false).get("code")).isEqualTo("wrong-pin");
		assertThat(acting(kiosk)).isNull();
		assertThat(identify(kiosk, this.maxProfile, "2468", false).status()).isEqualTo(200);

		kiosk.post("/api/kiosk/calendars/" + this.shared + "/events", timed("Max was here"));
		assertThat(this.events.ofType(EventEdited.class)).singleElement()
			.satisfies(edit -> assertThat(edit.userId().toString()).isEqualTo(id(this.max)));
	}

	@Test
	void wrongPinsLockItUntilItsOwnerSignsInFully() {
		this.max.put(profile(this.maxProfile, "/pin"), Map.of("pin", "2468"));
		TestApi kiosk = kiosk("WRITE");
		for (int attempt = 1; attempt <= 4; attempt++) {
			assertThat(identify(kiosk, this.maxProfile, "000" + attempt, false).get("code")).isEqualTo("wrong-pin");
		}
		Response fifth = identify(kiosk, this.maxProfile, "0005", false);
		assertThat(fifth.status()).isEqualTo(423);
		assertThat(fifth.get("code")).isEqualTo("pin-locked");
		// The right PIN no longer helps, on this or any other screen.
		assertThat(identify(kiosk, this.maxProfile, "2468", false).status()).isEqualTo(423);
		assertThat(identify(kiosk("WRITE"), this.maxProfile, "2468", false).status()).isEqualTo(423);
		assertThat(profileView(this.maxProfile)).containsEntry("pinLocked", true);
		// Other people are unaffected.
		assertThat(identify(kiosk, this.kid, null, false).status()).isEqualTo(200);

		// Signing in with the password proves who he is and restores the PIN.
		signIn("max", PASSWORD);
		assertThat(profileView(this.maxProfile)).containsEntry("pinLocked", false);
		assertThat(identify(kiosk, this.maxProfile, "2468", false).status()).isEqualTo(200);

		// A correct entry resets the count, so occasional mistakes never add up to a lockout.
		for (int round = 0; round < 3; round++) {
			for (int attempt = 0; attempt < 3; attempt++) {
				identify(kiosk, this.maxProfile, "9999", false);
			}
			assertThat(identify(kiosk, this.maxProfile, "2468", false).status()).isEqualTo(200);
		}

		// Setting a new PIN also clears a lock, which is how a manager helps someone without a login.
		this.olivia.put(profile(this.kid, "/pin"), Map.of("pin", "1357"));
		for (int attempt = 0; attempt < 5; attempt++) {
			identify(kiosk, this.kid, "0000", false);
		}
		assertThat(identify(kiosk, this.kid, "1357", false).status()).isEqualTo(423);
		this.olivia.put(profile(this.kid, "/pin"), Map.of("pin", "8642"));
		assertThat(identify(kiosk, this.kid, "8642", false).status()).isEqualTo(200);
	}

	@Test
	void identifyingNeverRaisesWhatTheLinkOrTheShareAllows() {
		TestApi viewOnly = kiosk("READ");
		identify(viewOnly, this.oliviaProfile, null, false);
		assertThat(viewOnly.post("/api/kiosk/calendars/" + this.shared + "/events", timed("No")).get("code"))
			.isEqualTo("read-only");

		TestApi readWrite = kiosk("WRITE");
		identify(readWrite, this.oliviaProfile, null, false);
		// Shared for viewing only, and read-only at Google besides.
		assertThat(readWrite.post("/api/kiosk/calendars/" + this.school + "/events", timed("No")).get("code"))
			.isEqualTo("read-only");
		// Not shared with this household at all: it does not exist here, even though Olivia is identified
		// and could see Max's calendar nowhere either.
		assertThat(readWrite.post("/api/kiosk/calendars/" + this.maxPrivate + "/events", timed("No")).status())
			.isEqualTo(404);
		assertThat(google.writes).isEmpty();
	}

	@Test
	void theIdentificationEndsAfterInactivityAndActivityExtendsIt() {
		TestApi kiosk = kiosk("WRITE");
		identify(kiosk, this.oliviaProfile, null, false);
		Instant first = Instant.parse((String) acting(kiosk).get("expiresAt"));
		assertThat(Duration.between(Instant.now(), first)).isBetween(Duration.ofMinutes(4), Duration.ofMinutes(5));

		// Looking at the screen (reloads, state checks) is not activity.
		this.jdbc.update("update kiosk_device set acting_expires_at = now() + interval '30 seconds'");
		summaries(kiosk);
		assertThat(Duration.between(Instant.now(), Instant.parse((String) acting(kiosk).get("expiresAt"))))
			.isLessThan(Duration.ofSeconds(31));
		// Touching it is.
		Response active = kiosk.post("/api/kiosk/acting/activity", null);
		assertThat(active.status()).isEqualTo(200);
		assertThat(Duration.between(Instant.now(), Instant.parse((String) acting(kiosk).get("expiresAt"))))
			.isGreaterThan(Duration.ofMinutes(4));

		// Once the time has run out, nobody is identified and changes are refused again.
		this.jdbc.update("update kiosk_device set acting_expires_at = now() - interval '1 second'");
		assertThat(acting(kiosk)).isNull();
		assertThat(kiosk.post("/api/kiosk/calendars/" + this.shared + "/events", timed("Too late")).get("code"))
			.isEqualTo("who-are-you");
		assertThat(kiosk.post("/api/kiosk/acting/activity", null).get("acting")).isNull();

		// "Switch" or "done": signing out ends it at once.
		identify(kiosk, this.kid, null, false);
		assertThat(kiosk.delete("/api/kiosk/acting").status()).isEqualTo(204);
		assertThat(acting(kiosk)).isNull();
	}

	// ---- Unlock

	@Test
	void unlockingShowsAndEditsThatPersonsOwnCalendarsForAShorterTime() {
		TestApi kiosk = kiosk("WRITE");
		assertThat(summaries(kiosk)).doesNotContain("Buy Olivia's present");

		// Not without the person's opt-in, and never without the PIN.
		this.max.put(profile(this.maxProfile, "/pin"), Map.of("pin", "2468"));
		assertThat(identify(kiosk, this.maxProfile, "2468", true).get("code")).isEqualTo("unlock-not-allowed");
		this.max.put(profile(this.maxProfile, "/kiosk-unlock"), Map.of("enabled", true));
		assertThat(identify(kiosk, this.maxProfile, "0000", true).get("code")).isEqualTo("wrong-pin");
		// Identified without unlocking: still only what is shared.
		identify(kiosk, this.maxProfile, "2468", false);
		assertThat(summaries(kiosk)).doesNotContain("Buy Olivia's present");

		Response unlocked = identify(kiosk, this.maxProfile, "2468", true);
		assertThat(unlocked.status()).isEqualTo(200);
		assertThat(unlocked.json()).containsEntry("unlocked", true);
		assertThat(Duration.between(Instant.now(), Instant.parse((String) unlocked.get("expiresAt"))))
			.isLessThan(Duration.ofMinutes(2).plusSeconds(1));

		assertThat(summaries(kiosk)).contains("Buy Olivia's present", "Dentist");
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> calendars = (List<Map<String, Object>>) kiosk.get("/api/kiosk/view").get("calendars");
		assertThat(calendars).extracting(entry -> String.valueOf(((Map<?, ?>) entry.get("calendar")).get("name")))
			.containsExactly("Olivia", "School", "Max private");
		Response created = kiosk.post("/api/kiosk/calendars/" + this.maxPrivate + "/events", timed("Order the cake"));
		assertThat(created.status()).as(created.body()).isEqualTo(201);
		assertThat(google.stored("max@example.org", (String) created.get("id"))).containsEntry("summary", "Order the cake");

		// "Lock now": he stays identified, his own calendars are put away.
		assertThat(kiosk.post("/api/kiosk/acting/lock", null).status()).isEqualTo(204);
		assertThat(acting(kiosk)).containsEntry("profileId", this.maxProfile).containsEntry("unlocked", false);
		assertThat(summaries(kiosk)).doesNotContain("Buy Olivia's present", "Order the cake");
		assertThat(kiosk.post("/api/kiosk/calendars/" + this.maxPrivate + "/events", timed("No")).status()).isEqualTo(404);

		// It also ends by itself, and with it the view of his calendars.
		identify(kiosk, this.maxProfile, "2468", true);
		this.jdbc.update("update kiosk_device set acting_expires_at = now() - interval '1 second'");
		assertThat(summaries(kiosk)).doesNotContain("Buy Olivia's present");
		assertThat(kiosk.get("/api/kiosk/view").body()).doesNotContain("Max private");
	}

	@Test
	void unlockingShowsOnlyThatPersonsOwnCalendarsAndRespectsAViewOnlyLink() {
		maxOptsIn();
		// Olivia has a calendar of her own that she shares with nobody.
		google.calendar("olivia.work@example.org", "olivia.work@example.org", "Olivia work", "owner", true);
		google.event("olivia.work@example.org", Map.of("id", "review", "summary", "Salary review", "start",
				Map.of("date", "2026-12-15"), "end", Map.of("date", "2026-12-16")));
		refresh(this.olivia, connect(this.olivia, "olivia.work@example.org", null));

		TestApi viewOnly = kiosk("READ");
		identify(viewOnly, this.maxProfile, "2468", true);
		// Max's own calendar shows; Olivia's unshared one does not.
		assertThat(summaries(viewOnly)).contains("Buy Olivia's present").doesNotContain("Salary review");
		// A view-only screen stays view-only, for his own calendars too.
		assertThat(viewOnly.get("/api/kiosk/events" + DECEMBER).jsonList())
			.allSatisfy(event -> assertThat(event).containsEntry("canWrite", false));
		assertThat(viewOnly.post("/api/kiosk/calendars/" + this.maxPrivate + "/events", timed("No")).get("code"))
			.isEqualTo("read-only");
	}

	@Test
	void anUnlockedKioskStillReachesNothingButTheCalendar() {
		maxOptsIn();
		TestApi kiosk = kiosk("WRITE");
		assertThat(identify(kiosk, this.maxProfile, "2468", true).status()).isEqualTo(200);

		// Connections, sharing, credentials and household management all need a full login.
		assertThat(kiosk.get("/api/connections").status()).isEqualTo(401);
		assertThat(kiosk.post("/api/connections/google/start", Map.of()).status()).isEqualTo(401);
		assertThat(kiosk.put("/api/calendars/" + this.maxPrivate + "/shares/" + this.home, Map.of("permission", "READ"))
			.status()).isEqualTo(401);
		assertThat(kiosk.delete("/api/calendars/" + this.shared + "/shares/" + this.home).status()).isEqualTo(401);
		assertThat(kiosk.put("/api/account/password", Map.of("currentPassword", PASSWORD, "newPassword", "another one"))
			.status()).isEqualTo(401);
		assertThat(kiosk.put(profile(this.maxProfile, "/pin"), Map.of("pin", "1111")).status()).isEqualTo(401);
		assertThat(kiosk.put(profile(this.maxProfile, "/kiosk-unlock"), Map.of("enabled", false)).status()).isEqualTo(401);
		assertThat(kiosk.get("/api/households/" + this.home).status()).isEqualTo(401);
		assertThat(kiosk.post("/api/households/" + this.home + "/members", Map.of("username", "admin")).status())
			.isEqualTo(401);
		assertThat(kiosk.post("/api/households/" + this.home + "/kiosk-links", Map.of("name", "x", "permission", "WRITE"))
			.status()).isEqualTo(401);
		assertThat(kiosk.get("/api/views/personal").status()).isEqualTo(401);
		assertThat(kiosk.get("/api/auth/me").status()).isEqualTo(401);
	}

}
