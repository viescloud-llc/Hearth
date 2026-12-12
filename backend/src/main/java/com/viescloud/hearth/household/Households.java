package com.viescloud.hearth.household;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.viescloud.hearth.household.Views.HouseholdDetail;
import com.viescloud.hearth.household.Views.HouseholdSearchResult;
import com.viescloud.hearth.household.Views.HouseholdSummary;
import com.viescloud.hearth.household.Views.JoinRequestView;
import com.viescloud.hearth.household.Views.MyJoinRequest;
import com.viescloud.hearth.household.Views.ProfileView;
import com.viescloud.hearth.identity.Notifications;
import com.viescloud.hearth.identity.UserAccount;
import com.viescloud.hearth.identity.Users;
import com.viescloud.hearth.web.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Households, their profiles and who may do what in them. Every method takes the acting user and
 * enforces the specification's permissions table itself, so no caller can skip a check.
 */
@Service
@Transactional
public class Households {

	private static final List<String> COLOURS = List.of("#c2552d", "#2e7d4f", "#2f6fb3", "#8a4fb0", "#b8860b",
			"#c2417a", "#2a8c8c", "#6b6b6b");

	private final HouseholdRepository households;

	private final ProfileRepository profiles;

	private final JoinRequestRepository joinRequests;

	private final Users users;

	private final Notifications notifications;

	private final ApplicationEventPublisher events;

	private final ProfilePins pins;

	Households(HouseholdRepository households, ProfileRepository profiles, JoinRequestRepository joinRequests,
			Users users, Notifications notifications, ApplicationEventPublisher events, ProfilePins pins) {
		this.pins = pins;
		this.households = households;
		this.profiles = profiles;
		this.joinRequests = joinRequests;
		this.users = users;
		this.notifications = notifications;
		this.events = events;
	}

	/** A user's place in a household. */
	public record Membership(UUID householdId, UUID profileId, HouseholdRole role) {
	}

	// ---- For other modules

	@Transactional(readOnly = true)
	public Optional<Membership> membership(UUID householdId, UUID userId) {
		return this.profiles.findByHouseholdIdAndUserId(householdId, userId)
			.map(profile -> new Membership(householdId, profile.getId(), profile.getRole()));
	}

	/** Fails as if the household did not exist when the user is not in it. */
	@Transactional(readOnly = true)
	public Membership requireMember(UUID householdId, UUID userId) {
		return membership(householdId, userId).orElseThrow(Households::noSuchHousehold);
	}

	@Transactional(readOnly = true)
	public Membership requireManager(UUID householdId, UUID userId) {
		Membership membership = requireMember(householdId, userId);
		if (!membership.role().canManage()) {
			throw ApiException.forbidden("not-a-manager", "Only the owner or a maintainer can do that.");
		}
		return membership;
	}

	/** Every household the user belongs to. */
	@Transactional(readOnly = true)
	public List<Membership> membershipsOf(UUID userId) {
		return this.profiles.findByUserIdOrderByCreatedAt(userId)
			.stream()
			.map(profile -> new Membership(profile.getHouseholdId(), profile.getId(), profile.getRole()))
			.toList();
	}

	/** The users who manage a household: its owner and maintainers. */
	@Transactional(readOnly = true)
	public List<UUID> managerUserIds(UUID householdId) {
		return this.profiles.findByHouseholdIdOrderByCreatedAt(householdId)
			.stream()
			.filter(profile -> !profile.isStandalone() && profile.getRole().canManage())
			.map(Profile::getUserId)
			.toList();
	}

	/** A profile as other modules may show it. */
	public record ProfileSummary(UUID id, UUID householdId, UUID userId, String displayName, String colour,
			String avatar) {
	}

	@Transactional(readOnly = true)
	public Optional<ProfileSummary> profile(UUID profileId) {
		return this.profiles.findById(profileId)
			.map(profile -> new ProfileSummary(profile.getId(), profile.getHouseholdId(), profile.getUserId(), profile.getDisplayName(),
					profile.getColour(), profile.getAvatar()));
	}

	@Transactional(readOnly = true)
	public List<ProfileSummary> profilesOf(UUID householdId) {
		return this.profiles.findByHouseholdIdOrderByCreatedAt(householdId)
			.stream()
			.map(profile -> new ProfileSummary(profile.getId(), profile.getHouseholdId(), profile.getUserId(), profile.getDisplayName(),
					profile.getColour(), profile.getAvatar()))
			.toList();
	}

	@Transactional(readOnly = true)
	public boolean hasProfile(UUID householdId, UUID profileId) {
		return this.profiles.findByIdAndHouseholdId(profileId, householdId).isPresent();
	}

	@Transactional(readOnly = true)
	public Optional<String> nameOf(UUID householdId) {
		return this.households.findById(householdId).map(Household::getName);
	}

	// ---- Households

	@Transactional(readOnly = true)
	List<HouseholdSummary> listFor(UUID userId) {
		return this.profiles.findByUserIdOrderByCreatedAt(userId)
			.stream()
			.map(profile -> new HouseholdSummary(profile.getHouseholdId(),
					this.households.findById(profile.getHouseholdId()).orElseThrow().getName(), profile.getRole(),
					profile.getId()))
			.toList();
	}

	HouseholdDetail create(UUID userId, String name) {
		UserAccount creator = this.users.find(userId).orElseThrow();
		Household household = this.households.save(new Household(name.strip()));
		this.profiles.save(new Profile(household.getId(), userId, HouseholdRole.OWNER, creator.displayName(),
				COLOURS.get(0), null));
		return detail(household.getId(), userId);
	}

	@Transactional(readOnly = true)
	HouseholdDetail detail(UUID householdId, UUID userId) {
		Membership membership = requireMember(householdId, userId);
		Household household = this.households.findById(householdId).orElseThrow();
		List<ProfileView> views = this.profiles.findByHouseholdIdOrderByCreatedAt(householdId)
			.stream()
			.map(this::view)
			.toList();
		return new HouseholdDetail(household.getId(), household.getName(), household.isDiscoverable(),
				membership.role(), membership.profileId(), views);
	}

	HouseholdDetail update(UUID householdId, UUID userId, String name, boolean discoverable) {
		requireManager(householdId, userId);
		Household household = this.households.findById(householdId).orElseThrow();
		household.setName(name.strip());
		household.setDiscoverable(discoverable);
		return detail(householdId, userId);
	}

	void delete(UUID householdId, UUID userId) {
		requireOwner(householdId, userId);
		List<Profile> members = this.profiles.findByHouseholdIdOrderByCreatedAt(householdId);
		String name = this.households.findById(householdId).orElseThrow().getName();
		this.households.deleteById(householdId);
		for (Profile member : members) {
			if (!member.isStandalone()) {
				this.events.publishEvent(new MembershipEnded(householdId, member.getUserId()));
				if (!member.getUserId().equals(userId)) {
					this.notifications.notify(member.getUserId(), "The household \"" + name + "\" was deleted.");
				}
			}
		}
		this.events.publishEvent(new HouseholdDeleted(householdId));
	}

	// ---- Profiles

	ProfileView createStandaloneProfile(UUID householdId, UUID userId, String displayName, String colour,
			String avatar) {
		requireManager(householdId, userId);
		Profile profile = new Profile(householdId, null, HouseholdRole.MEMBER, displayName.strip(),
				(colour != null) ? colour : nextColour(householdId), blankToNull(avatar));
		return view(this.profiles.save(profile));
	}

	/** People edit their own profile; managers edit the profiles of people without a login. */
	ProfileView updateProfile(UUID householdId, UUID userId, UUID profileId, String displayName, String colour,
			String avatar) {
		Membership actor = requireMember(householdId, userId);
		Profile profile = requireProfile(householdId, profileId);
		boolean own = profile.getId().equals(actor.profileId());
		if (!own && !(profile.isStandalone() && actor.role().canManage())) {
			throw ApiException.forbidden("not-your-profile", "You cannot change that profile.");
		}
		profile.setDisplayName(displayName.strip());
		if (colour != null) {
			profile.setColour(colour);
		}
		profile.setAvatar(blankToNull(avatar));
		return view(profile);
	}

	/** Leaving (one's own profile) or removing someone else. */
	void removeProfile(UUID householdId, UUID userId, UUID profileId) {
		Membership actor = requireMember(householdId, userId);
		Profile profile = requireProfile(householdId, profileId);
		boolean own = profile.getId().equals(actor.profileId());
		if (profile.getRole() == HouseholdRole.OWNER) {
			throw ApiException.conflict("owner-cannot-leave",
					"The owner cannot leave or be removed. Transfer ownership first.");
		}
		if (!own) {
			if (!actor.role().canManage()) {
				throw ApiException.forbidden("not-a-manager", "Only the owner or a maintainer can do that.");
			}
			if (profile.getRole() == HouseholdRole.MAINTAINER && actor.role() != HouseholdRole.OWNER) {
				throw ApiException.forbidden("not-the-owner", "Only the owner can remove a maintainer.");
			}
		}
		this.profiles.delete(profile);
		if (!profile.isStandalone()) {
			this.events.publishEvent(new MembershipEnded(householdId, profile.getUserId()));
			if (!own) {
				this.notifications.notify(profile.getUserId(),
						"You were removed from the household \"" + householdName(householdId) + "\".");
			}
		}
	}

	/** Adds a user found by exact username. */
	ProfileView addMember(UUID householdId, UUID userId, String username) {
		requireManager(householdId, userId);
		UserAccount user = requireUser(username);
		requireNotMember(householdId, user);
		Profile profile = this.profiles.save(new Profile(householdId, user.id(), HouseholdRole.MEMBER,
				user.displayName(), nextColour(householdId), null));
		closePendingRequest(householdId, user.id());
		this.notifications.notify(user.id(),
				"You were added to the household \"" + householdName(householdId) + "\".");
		return view(profile);
	}

	/** Gives a profile without a login to a user; everything else about the profile stays. */
	ProfileView linkProfile(UUID householdId, UUID userId, UUID profileId, String username) {
		requireManager(householdId, userId);
		Profile profile = requireProfile(householdId, profileId);
		if (!profile.isStandalone()) {
			throw ApiException.conflict("already-linked", "That profile already belongs to a user.");
		}
		UserAccount user = requireUser(username);
		requireNotMember(householdId, user);
		profile.setUserId(user.id());
		closePendingRequest(householdId, user.id());
		this.notifications.notify(user.id(), "You were added to the household \"" + householdName(householdId)
				+ "\" as \"" + profile.getDisplayName() + "\".");
		return view(profile);
	}

	/** Appoints or removes a maintainer. */
	ProfileView setRole(UUID householdId, UUID userId, UUID profileId, HouseholdRole role) {
		requireOwner(householdId, userId);
		Profile profile = requireProfile(householdId, profileId);
		if (role == HouseholdRole.OWNER || profile.getRole() == HouseholdRole.OWNER) {
			throw ApiException.badRequest("use-transfer", "Ownership changes hands only by transferring it.");
		}
		if (profile.isStandalone()) {
			throw ApiException.conflict("no-login", "A profile without a login cannot be a maintainer.");
		}
		profile.setRole(role);
		return view(profile);
	}

	HouseholdDetail transferOwnership(UUID householdId, UUID userId, UUID profileId) {
		Membership owner = requireOwner(householdId, userId);
		Profile successor = requireProfile(householdId, profileId);
		if (successor.isStandalone()) {
			throw ApiException.conflict("no-login", "A profile without a login cannot own a household.");
		}
		if (successor.getId().equals(owner.profileId())) {
			return detail(householdId, userId);
		}
		// Demote first: the database allows only one owner at any moment.
		this.profiles.findById(owner.profileId()).orElseThrow().setRole(HouseholdRole.MAINTAINER);
		this.profiles.flush();
		successor.setRole(HouseholdRole.OWNER);
		this.profiles.flush();
		this.notifications.notify(successor.getUserId(),
				"You are now the owner of the household \"" + householdName(householdId) + "\".");
		return detail(householdId, userId);
	}

	// ---- Finding and joining

	/** Discoverable households with exactly this name, ignoring case. */
	@Transactional(readOnly = true)
	List<HouseholdSearchResult> search(UUID userId, String name) {
		return this.households.findDiscoverableByName(name.strip()).stream().map(household -> {
			UUID id = household.getId();
			String ownerName = this.profiles.findByHouseholdIdAndRole(id, HouseholdRole.OWNER)
				.map(Profile::getDisplayName)
				.orElse("");
			return new HouseholdSearchResult(id, household.getName(), ownerName,
					this.profiles.findByHouseholdIdAndUserId(id, userId).isPresent(),
					pendingRequest(id, userId).isPresent());
		}).toList();
	}

	void requestToJoin(UUID householdId, UUID userId) {
		Household household = this.households.findById(householdId)
			.filter(Household::isDiscoverable)
			.orElseThrow(Households::noSuchHousehold);
		UserAccount user = this.users.find(userId).orElseThrow();
		requireNotMember(householdId, user);
		if (pendingRequest(householdId, userId).isPresent()) {
			throw ApiException.conflict("already-requested", "You have already asked to join that household.");
		}
		this.joinRequests.save(new JoinRequest(householdId, userId));
		for (Profile profile : this.profiles.findByHouseholdIdOrderByCreatedAt(householdId)) {
			if (!profile.isStandalone() && profile.getRole().canManage()) {
				this.notifications.notify(profile.getUserId(),
						user.displayName() + " (" + user.username() + ") asked to join \"" + household.getName() + "\".");
			}
		}
	}

	@Transactional(readOnly = true)
	List<MyJoinRequest> requestsBy(UUID userId) {
		return this.joinRequests.findByUserIdAndStateOrderByCreatedAt(userId, JoinRequest.State.PENDING)
			.stream()
			.map(request -> new MyJoinRequest(request.getId(), request.getHouseholdId(),
					householdName(request.getHouseholdId()), request.getCreatedAt()))
			.toList();
	}

	@Transactional(readOnly = true)
	List<JoinRequestView> pendingRequests(UUID householdId, UUID userId) {
		requireManager(householdId, userId);
		return this.joinRequests.findByHouseholdIdAndStateOrderByCreatedAt(householdId, JoinRequest.State.PENDING)
			.stream()
			.map(request -> {
				UserAccount requester = this.users.find(request.getUserId()).orElseThrow();
				return new JoinRequestView(request.getId(), requester.id(), requester.username(),
						requester.displayName(), request.getCreatedAt());
			})
			.toList();
	}

	void decideRequest(UUID householdId, UUID userId, UUID requestId, boolean accept) {
		requireManager(householdId, userId);
		JoinRequest request = this.joinRequests
			.findByIdAndHouseholdIdAndState(requestId, householdId, JoinRequest.State.PENDING)
			.orElseThrow(() -> ApiException.notFound("no-such-request", "That request is no longer waiting."));
		request.decide(accept ? JoinRequest.State.ACCEPTED : JoinRequest.State.DECLINED);
		String name = householdName(householdId);
		if (accept) {
			UserAccount requester = this.users.find(request.getUserId()).orElseThrow();
			if (this.profiles.findByHouseholdIdAndUserId(householdId, requester.id()).isEmpty()) {
				this.profiles.save(new Profile(householdId, requester.id(), HouseholdRole.MEMBER,
						requester.displayName(), nextColour(householdId), null));
			}
			this.notifications.notify(requester.id(), "Your request to join \"" + name + "\" was accepted.");
		}
		else {
			this.notifications.notify(request.getUserId(), "Your request to join \"" + name + "\" was declined.");
		}
	}

	// ---- Helpers

	private Membership requireOwner(UUID householdId, UUID userId) {
		Membership membership = requireMember(householdId, userId);
		if (membership.role() != HouseholdRole.OWNER) {
			throw ApiException.forbidden("not-the-owner", "Only the owner can do that.");
		}
		return membership;
	}

	private Profile requireProfile(UUID householdId, UUID profileId) {
		return this.profiles.findByIdAndHouseholdId(profileId, householdId)
			.orElseThrow(() -> ApiException.notFound("no-such-profile", "That profile does not exist."));
	}

	private UserAccount requireUser(String username) {
		return this.users.findByUsername(username)
			.orElseThrow(() -> ApiException.notFound("no-such-user", "No user has exactly that username."));
	}

	private void requireNotMember(UUID householdId, UserAccount user) {
		if (this.profiles.findByHouseholdIdAndUserId(householdId, user.id()).isPresent()) {
			throw ApiException.conflict("already-a-member", user.username() + " is already in this household.");
		}
	}

	private Optional<JoinRequest> pendingRequest(UUID householdId, UUID userId) {
		return this.joinRequests.findByHouseholdIdAndUserIdAndState(householdId, userId, JoinRequest.State.PENDING);
	}

	private void closePendingRequest(UUID householdId, UUID userId) {
		pendingRequest(householdId, userId).ifPresent(request -> request.decide(JoinRequest.State.ACCEPTED));
	}

	private String householdName(UUID householdId) {
		return this.households.findById(householdId).map(Household::getName).orElse("");
	}

	private String nextColour(UUID householdId) {
		return COLOURS.get((int) (this.profiles.countByHouseholdId(householdId) % COLOURS.size()));
	}

	private ProfileView view(Profile profile) {
		String username = profile.isStandalone() ? null
				: this.users.find(profile.getUserId()).map(UserAccount::username).orElse(null);
		ProfilePins.Status pin = this.pins.status(profile.getId());
		return new ProfileView(profile.getId(), profile.getDisplayName(), profile.getColour(), profile.getAvatar(),
				profile.getRole(), profile.getUserId(), username, pin.hasPin(), pin.locked(), pin.kioskUnlock());
	}

	private static String blankToNull(String value) {
		return (value == null || value.isBlank()) ? null : value.strip();
	}

	private static ApiException noSuchHousehold() {
		return ApiException.notFound("no-such-household", "That household does not exist.");
	}

}
