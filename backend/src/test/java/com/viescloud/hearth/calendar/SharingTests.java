package com.viescloud.hearth.calendar;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.viescloud.hearth.TestApi;
import com.viescloud.hearth.TestApi.Response;
import com.viescloud.hearth.calendar.CalendarAccess.Level;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class SharingTests extends GoogleIntegrationTest {

	@Autowired
	CalendarAccess access;

	TestApi mia;

	String home;

	String cabin;

	String connection;

	/** Olivia's own calendar, which her Google account may change. */
	String personal;

	/** A calendar Olivia's Google account may only view. */
	String school;

	@BeforeEach
	void household() {
		this.mia = createUserAndSignIn(this.admin, "mia");
		// Olivia owns Home (with Max) and Cabin (with Mia).
		this.home = (String) this.olivia.post("/api/households", Map.of("name", "Home")).get("id");
		this.cabin = (String) this.olivia.post("/api/households", Map.of("name", "Cabin")).get("id");
		this.olivia.post("/api/households/" + this.home + "/members", Map.of("username", "max"));
		this.olivia.post("/api/households/" + this.cabin + "/members", Map.of("username", "mia"));

		familyCalendar();
		this.connection = connect(this.olivia, "olivia@example.org", null);
		List<Map<String, Object>> calendars = refresh(this.olivia, this.connection);
		this.personal = (String) calendars.get(0).get("id");
		this.school = (String) calendars.get(1).get("id");
	}

	private Response share(TestApi browser, String calendar, String household, String permission, String profile) {
		Map<String, Object> body = new HashMap<>();
		body.put("permission", permission);
		body.put("taggedProfileId", profile);
		return browser.put("/api/calendars/" + calendar + "/shares/" + household, body);
	}

	private List<Map<String, Object>> shared(TestApi browser, String household) {
		Response response = browser.get("/api/households/" + household + "/calendars");
		assertThat(response.status()).as(response.body()).isEqualTo(200);
		return response.jsonList();
	}

	private Level level(TestApi browser, String calendar) {
		return this.access.levelFor(UUID.fromString(id(browser)), UUID.fromString(calendar));
	}

	private String profile(TestApi viewer, String household, String displayName) {
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> profiles = (List<Map<String, Object>>) viewer.get("/api/households/" + household)
			.get("profiles");
		return (String) profiles.stream()
			.filter(profile -> displayName.equals(profile.get("displayName")))
			.findFirst()
			.orElseThrow()
			.get("id");
	}

	@Test
	void nothingIsVisibleToAHouseholdUntilItIsShared() {
		assertThat(shared(this.max, this.home)).isEmpty();
		assertThat(shared(this.olivia, this.home)).isEmpty();
		assertThat(level(this.olivia, this.personal)).isEqualTo(Level.WRITE);
		assertThat(level(this.olivia, this.school)).isEqualTo(Level.READ);
		// Living in the same household gives no access by itself; nor does being instance admin.
		assertThat(level(this.max, this.personal)).isEqualTo(Level.NONE);
		assertThat(level(this.admin, this.personal)).isEqualTo(Level.NONE);
		assertThat(this.olivia.get("/api/connections/" + this.connection + "/calendars").jsonList().get(0))
			.containsEntry("shares", List.of());
	}

	@Test
	void sharingForViewingLetsTheHouseholdSeeButNotChange() {
		Response sharedNow = share(this.olivia, this.personal, this.home, "READ", null);
		assertThat(sharedNow.status()).isEqualTo(200);
		assertThat(sharedNow.json()).containsEntry("householdId", this.home).containsEntry("permission", "READ");

		assertThat(shared(this.max, this.home)).singleElement()
			.satisfies(calendar -> assertThat(calendar).containsEntry("id", this.personal)
				.containsEntry("name", "Olivia")
				.containsEntry("permission", "READ")
				.containsEntry("householdOwned", false)
				.containsEntry("sharedByProfileId", profile(this.max, this.home, "olivia")));
		assertThat(level(this.max, this.personal)).isEqualTo(Level.READ);
		this.access.requireRead(UUID.fromString(id(this.max)), UUID.fromString(this.personal));
		assertThat(org.assertj.core.api.Assertions
			.catchThrowableOfType(com.viescloud.hearth.web.ApiException.class,
					() -> this.access.requireWrite(UUID.fromString(id(this.max)), UUID.fromString(this.personal)))
			.getCode()).isEqualTo("read-only");

		// Only that calendar, only that household, and nobody outside it.
		assertThat(level(this.max, this.school)).isEqualTo(Level.NONE);
		assertThat(level(this.mia, this.personal)).isEqualTo(Level.NONE);
		assertThat(shared(this.mia, this.cabin)).isEmpty();
		assertThat(this.mia.get("/api/households/" + this.home + "/calendars").status()).isEqualTo(404);
		assertThat(org.assertj.core.api.Assertions
			.catchThrowableOfType(com.viescloud.hearth.web.ApiException.class,
					() -> this.access.requireRead(UUID.fromString(id(this.mia)), UUID.fromString(this.personal)))
			.getCode()).isEqualTo("no-such-calendar");
	}

	@Test
	void eachHouseholdHasItsOwnShare() {
		share(this.olivia, this.personal, this.home, "WRITE", null);
		share(this.olivia, this.personal, this.cabin, "READ", null);
		assertThat(shared(this.max, this.home).get(0)).containsEntry("permission", "WRITE");
		assertThat(shared(this.mia, this.cabin).get(0)).containsEntry("permission", "READ");
		assertThat(level(this.max, this.personal)).isEqualTo(Level.WRITE);
		assertThat(level(this.mia, this.personal)).isEqualTo(Level.READ);

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> shares = (List<Map<String, Object>>) this.olivia
			.get("/api/connections/" + this.connection + "/calendars")
			.jsonList()
			.get(0)
			.get("shares");
		assertThat(shares).extracting(s -> s.get("householdId") + ":" + s.get("permission"))
			.containsExactlyInAnyOrder(this.home + ":WRITE", this.cabin + ":READ");

		// Changing one leaves the other; removing one leaves the other.
		share(this.olivia, this.personal, this.home, "READ", null);
		assertThat(level(this.max, this.personal)).isEqualTo(Level.READ);
		assertThat(this.olivia.delete("/api/calendars/" + this.personal + "/shares/" + this.cabin).status())
			.isEqualTo(204);
		assertThat(shared(this.mia, this.cabin)).isEmpty();
		assertThat(level(this.mia, this.personal)).isEqualTo(Level.NONE);
		assertThat(level(this.max, this.personal)).isEqualTo(Level.READ);
	}

	@Test
	void onlyWhoeverManagesTheConnectionSharesAndOnlyWithTheirOwnHouseholds() {
		// Max is in Home but the calendar is Olivia's: to him it does not exist until shared, and never to manage.
		assertThat(share(this.max, this.personal, this.home, "READ", null).status()).isEqualTo(404);
		share(this.olivia, this.personal, this.home, "WRITE", null);
		assertThat(share(this.max, this.personal, this.home, "READ", null).status()).isEqualTo(404);
		assertThat(this.max.delete("/api/calendars/" + this.personal + "/shares/" + this.home).status()).isEqualTo(404);
		assertThat(level(this.max, this.personal)).isEqualTo(Level.WRITE);

		// Olivia cannot push her calendar into a household she is not in.
		String elsewhere = (String) this.mia.post("/api/households", Map.of("name", "Elsewhere")).get("id");
		assertThat(share(this.olivia, this.personal, elsewhere, "READ", null).status()).isEqualTo(404);
		assertThat(share(this.olivia, this.personal, UUID.randomUUID().toString(), "READ", null).status())
			.isEqualTo(404);
		assertThat(browser().get("/api/households/" + this.home + "/calendars").status()).isEqualTo(401);
	}

	@Test
	void aCalendarTheAccountCanOnlyViewIsNeverSharedForChanging() {
		Response refused = share(this.olivia, this.school, this.home, "WRITE", null);
		assertThat(refused.status()).isEqualTo(409);
		assertThat(refused.get("code")).isEqualTo("read-only-at-provider");
		assertThat(share(this.olivia, this.school, this.home, "READ", null).status()).isEqualTo(200);
		assertThat(level(this.max, this.school)).isEqualTo(Level.READ);
	}

	@Test
	void aSharedCalendarCanBeTaggedToAProfileOfThatHousehold() {
		String kid = (String) this.olivia.post("/api/households/" + this.home + "/profiles", Map.of("displayName", "Kid"))
			.get("id");
		String miaInCabin = profile(this.olivia, this.cabin, "mia");

		assertThat(share(this.olivia, this.school, this.home, "READ", miaInCabin).get("code"))
			.isEqualTo("no-such-profile");
		assertThat(share(this.olivia, this.school, this.home, "READ", kid).json()).containsEntry("taggedProfileId", kid);
		assertThat(shared(this.max, this.home).get(0)).containsEntry("taggedProfileId", kid);

		// The tag can be changed or dropped, and goes when the profile goes; the share stays.
		share(this.olivia, this.school, this.home, "READ", null);
		assertThat(shared(this.max, this.home).get(0)).containsEntry("taggedProfileId", null);
		share(this.olivia, this.school, this.home, "READ", kid);
		this.olivia.delete("/api/households/" + this.home + "/profiles/" + kid);
		assertThat(shared(this.max, this.home)).singleElement()
			.satisfies(calendar -> assertThat(calendar).containsEntry("taggedProfileId", null));
	}

	@Test
	void leavingAHouseholdEndsWhatThatPersonSharedWithIt() {
		// Max shares his own calendar with Home; Olivia shares hers with Home and Cabin.
		google.calendar("max@example.org", "max@example.org", "Max", "owner", true);
		String maxConnection = connect(this.max, "max@example.org", null);
		String maxCalendar = (String) refresh(this.max, maxConnection).get(0).get("id");
		share(this.max, maxCalendar, this.home, "WRITE", null);
		share(this.olivia, this.personal, this.home, "READ", null);
		share(this.olivia, this.personal, this.cabin, "READ", null);
		assertThat(shared(this.olivia, this.home)).hasSize(2);

		this.max.delete("/api/households/" + this.home + "/profiles/" + profile(this.max, this.home, "max"));
		assertThat(shared(this.olivia, this.home)).extracting(c -> c.get("name")).containsExactly("Olivia");
		assertThat(level(this.olivia, maxCalendar)).isEqualTo(Level.NONE);
		assertThat(level(this.max, this.personal)).isEqualTo(Level.NONE);
		// Max keeps his connection and his copy; only the sharing ended.
		assertThat(level(this.max, maxCalendar)).isEqualTo(Level.WRITE);
		assertThat(this.max.get("/api/connections/" + maxConnection + "/calendars").jsonList().get(0))
			.containsEntry("shares", List.of())
			.containsEntry("eventCount", 0);

		// Being removed does the same, and other households are untouched.
		this.olivia.post("/api/households/" + this.home + "/members", Map.of("username", "max"));
		share(this.max, maxCalendar, this.home, "READ", null);
		this.olivia.delete("/api/households/" + this.home + "/profiles/" + profile(this.olivia, this.home, "max"));
		assertThat(shared(this.olivia, this.home)).extracting(c -> c.get("name")).containsExactly("Olivia");
		assertThat(shared(this.mia, this.cabin)).hasSize(1);

		// Deleting a household ends every share with it.
		this.olivia.delete("/api/households/" + this.home);
		assertThat(this.jdbc.queryForObject("select count(*) from share", Integer.class)).isEqualTo(1);
		assertThat(level(this.mia, this.personal)).isEqualTo(Level.READ);
	}

	@Test
	void sharesEndWithTheCalendarOrTheConnection() {
		share(this.olivia, this.school, this.home, "READ", null);
		share(this.olivia, this.personal, this.home, "READ", null);
		google.removeCalendar("olivia@example.org", "school");
		refresh(this.olivia, this.connection);
		assertThat(shared(this.max, this.home)).extracting(c -> c.get("name")).containsExactly("Olivia");
		assertThat(this.jdbc.queryForObject("select count(*) from share", Integer.class)).isEqualTo(1);

		this.olivia.delete("/api/connections/" + this.connection);
		assertThat(shared(this.max, this.home)).isEmpty();
		assertThat(this.jdbc.queryForObject("select count(*) from share", Integer.class)).isZero();
		assertThat(level(this.max, this.personal)).isEqualTo(Level.NONE);
	}

	@Test
	void aHouseholdsOwnConnectionIsSharedOnlyWithThatHousehold() {
		google.calendar("family@example.org", "family@example.org", "Family", "owner", true);
		String familyConnection = connect(this.olivia, "family@example.org", this.home);
		Map<String, Object> family = refresh(this.olivia, familyConnection).get(0);
		String familyCalendar = (String) family.get("id");
		assertThat(family).containsEntry("shareableWith", List.of(this.home));

		// Even a household's own calendar is private to its managers until shared.
		assertThat(level(this.max, familyCalendar)).isEqualTo(Level.NONE);
		assertThat(share(this.olivia, familyCalendar, this.cabin, "READ", null).status()).isEqualTo(404);
		assertThat(share(this.olivia, familyCalendar, this.home, "WRITE", null).status()).isEqualTo(200);
		assertThat(shared(this.max, this.home)).singleElement()
			.satisfies(calendar -> assertThat(calendar).containsEntry("householdOwned", true)
				.containsEntry("sharedByProfileId", null)
				.containsEntry("permission", "WRITE"));
		assertThat(level(this.max, familyCalendar)).isEqualTo(Level.WRITE);

		// It does not depend on any one member: the person who connected it can leave.
		String maxProfile = profile(this.olivia, this.home, "max");
		this.olivia.post("/api/households/" + this.home + "/transfer-ownership", Map.of("profileId", maxProfile));
		this.olivia.delete("/api/households/" + this.home + "/profiles/" + profile(this.olivia, this.home, "olivia"));
		assertThat(shared(this.max, this.home)).hasSize(1);
		assertThat(level(this.olivia, familyCalendar)).isEqualTo(Level.NONE);
	}

}
