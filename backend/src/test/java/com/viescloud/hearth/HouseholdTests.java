package com.viescloud.hearth;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.viescloud.hearth.TestApi.Response;
import com.viescloud.hearth.household.HouseholdDeleted;
import com.viescloud.hearth.household.MembershipEnded;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HouseholdTests extends IntegrationTest {

	TestApi admin;

	TestApi olivia;

	TestApi max;

	TestApi mia;

	String home;

	@BeforeEach
	void people() {
		this.admin = setUpInstance();
		this.olivia = createUserAndSignIn(this.admin, "olivia");
		this.max = createUserAndSignIn(this.admin, "max");
		this.mia = createUserAndSignIn(this.admin, "mia");
		Response created = this.olivia.post("/api/households", Map.of("name", "Home"));
		assertThat(created.status()).isEqualTo(201);
		this.home = (String) created.get("id");
	}

	private String path(String rest) {
		return "/api/households/" + this.home + rest;
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> profiles(TestApi browser) {
		return (List<Map<String, Object>>) browser.get(path("")).get("profiles");
	}

	private String profileId(TestApi viewer, String displayName) {
		return (String) profiles(viewer).stream()
			.filter(profile -> displayName.equals(profile.get("displayName")))
			.findFirst()
			.orElseThrow()
			.get("id");
	}

	private String add(String username) {
		Response added = this.olivia.post(path("/members"), Map.of("username", username));
		assertThat(added.status()).isEqualTo(201);
		return (String) added.get("id");
	}

	private List<String> notices(TestApi browser) {
		return browser.get("/api/notifications").jsonList().stream().map(n -> (String) n.get("message")).toList();
	}

	@Test
	void creatorBecomesOwnerAndOutsidersSeeNothing() {
		Response detail = this.olivia.get(path(""));
		assertThat(detail.json()).containsEntry("name", "Home").containsEntry("role", "OWNER");
		assertThat(profiles(this.olivia)).singleElement()
			.satisfies(profile -> assertThat(profile).containsEntry("displayName", "olivia")
				.containsEntry("role", "OWNER")
				.containsEntry("username", "olivia"));
		assertThat(this.olivia.get("/api/households").jsonList()).singleElement()
			.satisfies(summary -> assertThat(summary).containsEntry("id", this.home).containsEntry("role", "OWNER"));

		// Not for other users, and not for the instance admin either.
		for (TestApi outsider : List.of(this.max, this.admin)) {
			assertThat(outsider.get(path("")).status()).isEqualTo(404);
			assertThat(outsider.get("/api/households").jsonList()).isEmpty();
			assertThat(outsider.put(path(""), Map.of("name", "Mine", "discoverable", true)).status()).isEqualTo(404);
			assertThat(outsider.post(path("/members"), Map.of("username", "mia")).status()).isEqualTo(404);
			assertThat(outsider.delete(path("")).status()).isEqualTo(404);
		}
		assertThat(browser().get(path("")).status()).isEqualTo(401);
		assertThat(this.olivia.post("/api/households", Map.of("name", " ")).status()).isEqualTo(400);
	}

	@Test
	void aUserCanBelongToSeveralHouseholds() {
		add("max");
		String second = (String) this.max.post("/api/households", Map.of("name", "Cabin")).get("id");
		assertThat(this.max.get("/api/households").jsonList()).extracting(h -> h.get("name") + ":" + h.get("role"))
			.containsExactly("Home:MEMBER", "Cabin:OWNER");
		assertThat(this.olivia.get("/api/households/" + second).status()).isEqualTo(404);
	}

	@Test
	void usersAreAddedByExactUsernameAndNotified() {
		assertThat(this.olivia.post(path("/members"), Map.of("username", "ma")).get("code")).isEqualTo("no-such-user");
		Response added = this.olivia.post(path("/members"), Map.of("username", "MAX"));
		assertThat(added.status()).isEqualTo(201);
		assertThat(added.json()).containsEntry("role", "MEMBER").containsEntry("username", "max");
		assertThat(this.olivia.post(path("/members"), Map.of("username", "max")).get("code"))
			.isEqualTo("already-a-member");

		assertThat(this.max.get(path("")).json()).containsEntry("role", "MEMBER");
		assertThat(notices(this.max)).containsExactly("You were added to the household \"Home\".");
		assertThat(this.max.get("/api/notifications").jsonList().get(0)).containsEntry("read", false);
		assertThat(this.max.post("/api/notifications/read", null).status()).isEqualTo(204);
		assertThat(this.max.get("/api/notifications").jsonList().get(0)).containsEntry("read", true);
		assertThat(notices(this.mia)).isEmpty();

		// Members do not manage membership.
		assertThat(this.max.post(path("/members"), Map.of("username", "mia")).status()).isEqualTo(403);
	}

	@Test
	void profilesWithoutALoginAreManagedByManagersAndCanBeLinkedLater() {
		add("max");
		assertThat(this.max.post(path("/profiles"), Map.of("displayName", "Grandma")).status()).isEqualTo(403);
		assertThat(this.olivia.post(path("/profiles"), Map.of("displayName", "Kid", "colour", "red")).status())
			.isEqualTo(400);
		Response created = this.olivia.post(path("/profiles"),
				Map.of("displayName", "Kid", "colour", "#123456", "avatar", "🧒"));
		assertThat(created.status()).isEqualTo(201);
		assertThat(created.json()).containsEntry("role", "MEMBER")
			.containsEntry("colour", "#123456")
			.containsEntry("avatar", "🧒")
			.containsEntry("userId", null);
		String kid = (String) created.get("id");

		assertThat(this.olivia.put(path("/profiles/" + kid), Map.of("displayName", "Kiddo")).get("displayName"))
			.isEqualTo("Kiddo");
		assertThat(this.max.put(path("/profiles/" + kid), Map.of("displayName", "Nope")).status()).isEqualTo(403);
		// A profile without a login cannot hold a role.
		assertThat(this.olivia.put(path("/profiles/" + kid + "/role"), Map.of("role", "MAINTAINER")).get("code"))
			.isEqualTo("no-login");
		assertThat(this.olivia.post(path("/transfer-ownership"), Map.of("profileId", kid)).get("code"))
			.isEqualTo("no-login");

		// Linking: same profile, now with a user behind it.
		assertThat(this.max.post(path("/profiles/" + kid + "/link"), Map.of("username", "mia")).status())
			.isEqualTo(403);
		assertThat(this.olivia.post(path("/profiles/" + kid + "/link"), Map.of("username", "max")).get("code"))
			.isEqualTo("already-a-member");
		Response linked = this.olivia.post(path("/profiles/" + kid + "/link"), Map.of("username", "mia"));
		assertThat(linked.status()).isEqualTo(200);
		assertThat(linked.json()).containsEntry("id", kid)
			.containsEntry("displayName", "Kiddo")
			.containsEntry("colour", "#123456")
			.containsEntry("username", "mia");
		assertThat(this.mia.get(path("")).json()).containsEntry("profileId", kid);
		assertThat(notices(this.mia)).containsExactly("You were added to the household \"Home\" as \"Kiddo\".");
		assertThat(this.olivia.post(path("/profiles/" + kid + "/link"), Map.of("username", "admin")).get("code"))
			.isEqualTo("already-linked");
	}

	@Test
	void peopleEditTheirOwnProfileOnly() {
		String maxProfile = add("max");
		assertThat(this.max.put(path("/profiles/" + maxProfile), Map.of("displayName", "Maximilian", "colour", "#abcdef"))
			.json()).containsEntry("displayName", "Maximilian").containsEntry("colour", "#abcdef");
		// Not even the owner renames a person who has their own login.
		assertThat(this.olivia.put(path("/profiles/" + maxProfile), Map.of("displayName", "Maxi")).status())
			.isEqualTo(403);
		assertThat(this.max.put(path("/profiles/" + profileId(this.max, "olivia")), Map.of("displayName", "Liv"))
			.status()).isEqualTo(403);
	}

	@Test
	void findingAHouseholdAndAskingToJoin() {
		assertThat(this.max.get("/api/household-search?name=hom").jsonList()).isEmpty();
		assertThat(this.max.get("/api/household-search?name=HOME").jsonList()).singleElement()
			.satisfies(found -> assertThat(found).containsEntry("id", this.home)
				.containsEntry("ownerName", "olivia")
				.containsEntry("member", false)
				.containsEntry("requested", false));

		assertThat(this.max.post(path("/join-requests"), null).status()).isEqualTo(204);
		assertThat(this.max.post(path("/join-requests"), null).get("code")).isEqualTo("already-requested");
		assertThat(this.olivia.post(path("/join-requests"), null).get("code")).isEqualTo("already-a-member");
		assertThat(this.max.get("/api/household-search?name=Home").jsonList().get(0)).containsEntry("requested", true);
		assertThat(this.max.get("/api/join-requests").jsonList()).singleElement()
			.satisfies(mine -> assertThat(mine).containsEntry("householdName", "Home"));
		// Asking does not let anyone in.
		assertThat(this.max.get(path("")).status()).isEqualTo(404);
		assertThat(this.max.get(path("/join-requests")).status()).isEqualTo(404);
		assertThat(notices(this.olivia)).containsExactly("max (max) asked to join \"Home\".");

		this.mia.post(path("/join-requests"), null);
		List<Map<String, Object>> waiting = this.olivia.get(path("/join-requests")).jsonList();
		assertThat(waiting).extracting(r -> r.get("username")).containsExactly("max", "mia");

		String maxRequest = (String) waiting.get(0).get("id");
		String miaRequest = (String) waiting.get(1).get("id");
		assertThat(this.olivia.post(path("/join-requests/" + maxRequest + "/decision"), Map.of("accept", true)).status())
			.isEqualTo(204);
		assertThat(this.max.get(path("")).json()).containsEntry("role", "MEMBER");
		assertThat(notices(this.max)).containsExactly("Your request to join \"Home\" was accepted.");

		// A member cannot decide requests.
		assertThat(this.max.get(path("/join-requests")).status()).isEqualTo(403);
		assertThat(this.max.post(path("/join-requests/" + miaRequest + "/decision"), Map.of("accept", true)).status())
			.isEqualTo(403);

		assertThat(this.olivia.post(path("/join-requests/" + miaRequest + "/decision"), Map.of("accept", false))
			.status()).isEqualTo(204);
		assertThat(this.mia.get(path("")).status()).isEqualTo(404);
		assertThat(notices(this.mia)).containsExactly("Your request to join \"Home\" was declined.");
		assertThat(this.olivia.get(path("/join-requests")).jsonList()).isEmpty();
		assertThat(this.olivia.post(path("/join-requests/" + miaRequest + "/decision"), Map.of("accept", true)).status())
			.isEqualTo(404);
	}

	@Test
	void aHouseholdCanOptOutOfBeingFound() {
		assertThat(this.olivia.put(path(""), Map.of("name", "Home", "discoverable", false)).json())
			.containsEntry("discoverable", false);
		assertThat(this.max.get("/api/household-search?name=Home").jsonList()).isEmpty();
		assertThat(this.max.post(path("/join-requests"), null).status()).isEqualTo(404);
		// Still reachable by being added directly.
		add("max");
		assertThat(this.max.get(path("")).status()).isEqualTo(200);
		assertThat(this.max.put(path(""), Map.of("name", "Home", "discoverable", true)).status()).isEqualTo(403);
	}

	@Test
	void onlyTheOwnerAppointsMaintainersAndMaintainersManageMembers() {
		String maxProfile = add("max");
		String miaProfile = add("mia");
		assertThat(this.max.put(path("/profiles/" + miaProfile + "/role"), Map.of("role", "MAINTAINER")).status())
			.isEqualTo(403);
		assertThat(this.olivia.put(path("/profiles/" + maxProfile + "/role"), Map.of("role", "OWNER")).get("code"))
			.isEqualTo("use-transfer");
		assertThat(this.olivia.put(path("/profiles/" + maxProfile + "/role"), Map.of("role", "MAINTAINER")).json())
			.containsEntry("role", "MAINTAINER");

		// A maintainer manages members, profiles and settings...
		assertThat(this.max.post(path("/profiles"), Map.of("displayName", "Grandpa")).status()).isEqualTo(201);
		assertThat(this.max.put(path(""), Map.of("name", "Our home", "discoverable", true)).status()).isEqualTo(200);
		assertThat(this.max.post(path("/members"), Map.of("username", "admin")).status()).isEqualTo(201);
		// ...but not roles, ownership, or the household's existence.
		assertThat(this.max.put(path("/profiles/" + miaProfile + "/role"), Map.of("role", "MAINTAINER")).status())
			.isEqualTo(403);
		assertThat(this.max.post(path("/transfer-ownership"), Map.of("profileId", maxProfile)).status()).isEqualTo(403);
		assertThat(this.max.delete(path("")).status()).isEqualTo(403);

		// Maintainers remove members but not each other.
		this.olivia.put(path("/profiles/" + miaProfile + "/role"), Map.of("role", "MAINTAINER"));
		assertThat(this.max.delete(path("/profiles/" + miaProfile)).get("code")).isEqualTo("not-the-owner");
		assertThat(this.max.delete(path("/profiles/" + profileId(this.max, "admin"))).status()).isEqualTo(204);
		assertThat(this.olivia.put(path("/profiles/" + miaProfile + "/role"), Map.of("role", "MEMBER")).json())
			.containsEntry("role", "MEMBER");
		assertThat(this.max.delete(path("/profiles/" + miaProfile)).status()).isEqualTo(204);
	}

	@Test
	void ownershipIsTransferredAndThereIsAlwaysExactlyOneOwner() {
		String maxProfile = add("max");
		String oliviaProfile = profileId(this.olivia, "olivia");
		assertThat(this.olivia.delete(path("/profiles/" + oliviaProfile)).get("code")).isEqualTo("owner-cannot-leave");
		assertThat(this.max.delete(path("/profiles/" + oliviaProfile)).status()).isEqualTo(409);

		Response transferred = this.olivia.post(path("/transfer-ownership"), Map.of("profileId", maxProfile));
		assertThat(transferred.status()).isEqualTo(200);
		assertThat(transferred.json()).containsEntry("role", "MAINTAINER");
		assertThat(this.max.get(path("")).json()).containsEntry("role", "OWNER");
		assertThat(this.jdbc.queryForObject("select count(*) from profile where role = 'OWNER' and household_id = ?",
				Integer.class, UUID.fromString(this.home)))
			.isEqualTo(1);
		assertThat(notices(this.max)).contains("You are now the owner of the household \"Home\".");

		// The previous owner is now free to leave, and no longer decides the household's fate.
		assertThat(this.olivia.delete(path("")).status()).isEqualTo(403);
		assertThat(this.olivia.delete(path("/profiles/" + oliviaProfile)).status()).isEqualTo(204);
		assertThat(this.olivia.get(path("")).status()).isEqualTo(404);
	}

	@Test
	void leavingAndRemovalEndTheMembership() {
		String maxProfile = add("max");
		String miaProfile = add("mia");
		String maxId = id(this.max);
		String miaId = id(this.mia);

		assertThat(this.max.delete(path("/profiles/" + miaProfile)).status()).isEqualTo(403);
		assertThat(this.max.delete(path("/profiles/" + maxProfile)).status()).isEqualTo(204);
		assertThat(this.max.get(path("")).status()).isEqualTo(404);
		assertThat(this.max.get("/api/households").jsonList()).isEmpty();

		assertThat(this.olivia.delete(path("/profiles/" + miaProfile)).status()).isEqualTo(204);
		assertThat(this.mia.get(path("")).status()).isEqualTo(404);
		assertThat(notices(this.mia)).contains("You were removed from the household \"Home\".");
		assertThat(notices(this.max)).doesNotContain("You were removed from the household \"Home\".");

		assertThat(this.events.ofType(MembershipEnded.class)).containsExactly(
				new MembershipEnded(UUID.fromString(this.home), UUID.fromString(maxId)),
				new MembershipEnded(UUID.fromString(this.home), UUID.fromString(miaId)));
	}

	@Test
	void deletingAHouseholdRemovesItForEveryone() {
		add("max");
		this.olivia.post(path("/profiles"), Map.of("displayName", "Kid"));
		this.mia.post(path("/join-requests"), null);
		assertThat(this.max.delete(path("")).status()).isEqualTo(403);
		assertThat(this.olivia.delete(path("")).status()).isEqualTo(204);

		assertThat(this.olivia.get(path("")).status()).isEqualTo(404);
		assertThat(this.max.get("/api/households").jsonList()).isEmpty();
		assertThat(this.mia.get("/api/join-requests").jsonList()).isEmpty();
		assertThat(notices(this.max)).contains("The household \"Home\" was deleted.");
		assertThat(this.jdbc.queryForObject("select count(*) from profile", Integer.class)).isZero();
		assertThat(this.events.ofType(MembershipEnded.class)).hasSize(2);
		assertThat(this.events.ofType(HouseholdDeleted.class))
			.containsExactly(new HouseholdDeleted(UUID.fromString(this.home)));
	}

}
