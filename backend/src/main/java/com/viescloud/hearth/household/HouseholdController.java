package com.viescloud.hearth.household;

import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.viescloud.hearth.household.Views.HouseholdDetail;
import com.viescloud.hearth.household.Views.HouseholdSearchResult;
import com.viescloud.hearth.household.Views.HouseholdSummary;
import com.viescloud.hearth.household.Views.JoinRequestView;
import com.viescloud.hearth.household.Views.MyJoinRequest;
import com.viescloud.hearth.household.Views.ProfileView;
import com.viescloud.hearth.identity.AuthenticatedUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "households")
class HouseholdController {

	private static final String NAME_MESSAGE = "Enter a name of up to 60 characters.";

	private final Households households;

	private final ProfilePins pins;

	HouseholdController(Households households, ProfilePins pins) {
		this.households = households;
		this.pins = pins;
	}

	// ---- Households

	@GetMapping("/households")
	@Operation(operationId = "listHouseholds", summary = "The households the signed-in user belongs to")
	List<HouseholdSummary> list(@AuthenticationPrincipal AuthenticatedUser user) {
		return this.households.listFor(user.id());
	}

	record NewHousehold(@NotBlank(message = NAME_MESSAGE) @Size(max = 60, message = NAME_MESSAGE) String name) {
	}

	@PostMapping("/households")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createHousehold", summary = "Create a household; the creator becomes its owner")
	HouseholdDetail create(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody NewHousehold body) {
		return this.households.create(user.id(), body.name());
	}

	@GetMapping("/households/{householdId}")
	@Operation(operationId = "getHousehold", summary = "A household and its profiles, for its members")
	HouseholdDetail get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId) {
		return this.households.detail(householdId, user.id());
	}

	record HouseholdSettings(@NotBlank(message = NAME_MESSAGE) @Size(max = 60, message = NAME_MESSAGE) String name,
			@NotNull(message = "Say whether the household can be found.") Boolean discoverable) {
	}

	@PutMapping("/households/{householdId}")
	@Operation(operationId = "updateHousehold",
			summary = "Rename a household or change whether it can be found (owner and maintainers)")
	HouseholdDetail update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@Valid @RequestBody HouseholdSettings body) {
		return this.households.update(householdId, user.id(), body.name(), body.discoverable());
	}

	@DeleteMapping("/households/{householdId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "deleteHousehold", summary = "Delete a household (owner)")
	void delete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId) {
		this.households.delete(householdId, user.id());
	}

	// ---- Profiles

	record ProfileDetails(@NotBlank(message = NAME_MESSAGE) @Size(max = 60, message = NAME_MESSAGE) String displayName,
			@Schema(description = "Absent picks or keeps a colour") @Pattern(regexp = "^#[0-9a-fA-F]{6}$",
					message = "Colours are written like #c2552d.") String colour,
			@Schema(description = "A short text such as an emoji; empty for none") @Size(max = 8,
					message = "An avatar is at most 8 characters.") String avatar) {
	}

	@PostMapping("/households/{householdId}/profiles")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createProfile",
			summary = "Create a profile for someone without a login (owner and maintainers)")
	ProfileView createProfile(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@Valid @RequestBody ProfileDetails body) {
		return this.households.createStandaloneProfile(householdId, user.id(), body.displayName(), body.colour(),
				body.avatar());
	}

	@PutMapping("/households/{householdId}/profiles/{profileId}")
	@Operation(operationId = "updateProfile",
			summary = "Change one's own profile, or (owner and maintainers) a profile without a login")
	ProfileView updateProfile(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID profileId, @Valid @RequestBody ProfileDetails body) {
		return this.households.updateProfile(householdId, user.id(), profileId, body.displayName(), body.colour(),
				body.avatar());
	}

	@DeleteMapping("/households/{householdId}/profiles/{profileId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "removeProfile",
			summary = "Leave the household (own profile) or remove someone (owner and maintainers)")
	void removeProfile(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID profileId) {
		this.households.removeProfile(householdId, user.id(), profileId);
	}

	record Pin(@NotBlank(message = "A PIN is 4 to 8 digits.") String pin) {
	}

	@PutMapping("/households/{householdId}/profiles/{profileId}/pin")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "setProfilePin",
			summary = "Set or change a kiosk PIN: one's own, or (owner and maintainers) that of a profile without a login")
	void setPin(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID profileId, @Valid @RequestBody Pin body) {
		this.pins.set(householdId, user.id(), profileId, body.pin());
	}

	@DeleteMapping("/households/{householdId}/profiles/{profileId}/pin")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "removeProfilePin", summary = "Remove a kiosk PIN, and with it unlocking on kiosks")
	void removePin(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID profileId) {
		this.pins.remove(householdId, user.id(), profileId);
	}

	record KioskUnlock(@NotNull(message = "Say whether unlocking is allowed.") Boolean enabled) {
	}

	@PutMapping("/households/{householdId}/profiles/{profileId}/kiosk-unlock")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "setKioskUnlock",
			summary = "Allow or stop one's own PIN showing one's unshared calendars on the household's kiosks")
	void setKioskUnlock(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID profileId, @Valid @RequestBody KioskUnlock body) {
		this.pins.setKioskUnlock(householdId, user.id(), profileId, body.enabled());
	}

	record ByUsername(@NotBlank(message = "Enter the exact username.") String username) {
	}

	@PostMapping("/households/{householdId}/members")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "addMember", summary = "Add a user by exact username (owner and maintainers)")
	ProfileView addMember(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@Valid @RequestBody ByUsername body) {
		return this.households.addMember(householdId, user.id(), body.username());
	}

	@PostMapping("/households/{householdId}/profiles/{profileId}/link")
	@Operation(operationId = "linkProfile",
			summary = "Give a profile without a login to a user, by exact username (owner and maintainers)")
	ProfileView linkProfile(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID profileId, @Valid @RequestBody ByUsername body) {
		return this.households.linkProfile(householdId, user.id(), profileId, body.username());
	}

	record RoleChange(@NotNull(message = "Choose a role.") HouseholdRole role) {
	}

	@PutMapping("/households/{householdId}/profiles/{profileId}/role")
	@Operation(operationId = "setProfileRole", summary = "Appoint or remove a maintainer (owner)")
	ProfileView setRole(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID profileId, @Valid @RequestBody RoleChange body) {
		return this.households.setRole(householdId, user.id(), profileId, body.role());
	}

	record Successor(@NotNull(message = "Choose the new owner.") UUID profileId) {
	}

	@PostMapping("/households/{householdId}/transfer-ownership")
	@Operation(operationId = "transferOwnership",
			summary = "Hand the household to another member; the previous owner becomes a maintainer (owner)")
	HouseholdDetail transferOwnership(@AuthenticationPrincipal AuthenticatedUser user,
			@PathVariable UUID householdId, @Valid @RequestBody Successor body) {
		return this.households.transferOwnership(householdId, user.id(), body.profileId());
	}

	// ---- Finding and joining

	@GetMapping("/household-search")
	@Operation(operationId = "searchHouseholds",
			summary = "Findable households with exactly this name, ignoring case")
	List<HouseholdSearchResult> search(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam String name) {
		return this.households.search(user.id(), name);
	}

	@GetMapping("/join-requests")
	@Operation(operationId = "listOwnJoinRequests", summary = "The signed-in user's waiting requests to join")
	List<MyJoinRequest> ownRequests(@AuthenticationPrincipal AuthenticatedUser user) {
		return this.households.requestsBy(user.id());
	}

	@PostMapping("/households/{householdId}/join-requests")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "requestToJoin", summary = "Ask to join a findable household")
	void requestToJoin(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId) {
		this.households.requestToJoin(householdId, user.id());
	}

	@GetMapping("/households/{householdId}/join-requests")
	@Operation(operationId = "listJoinRequests", summary = "Requests waiting for a decision (owner and maintainers)")
	List<JoinRequestView> joinRequests(@AuthenticationPrincipal AuthenticatedUser user,
			@PathVariable UUID householdId) {
		return this.households.pendingRequests(householdId, user.id());
	}

	record Decision(@NotNull(message = "Accept or decline.") Boolean accept) {
	}

	@PostMapping("/households/{householdId}/join-requests/{requestId}/decision")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "decideJoinRequest", summary = "Accept or decline a request (owner and maintainers)")
	void decide(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID requestId, @Valid @RequestBody Decision body) {
		this.households.decideRequest(householdId, user.id(), requestId, body.accept());
	}

}
