package com.viescloud.hearth.household;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/** What the household API returns. */
final class Views {

	private Views() {
	}

	@Schema(requiredProperties = { "id", "name", "role", "profileId" })
	record HouseholdSummary(UUID id, String name, HouseholdRole role, UUID profileId) {
	}

	@Schema(requiredProperties = { "id", "displayName", "colour", "role", "hasPin", "pinLocked", "kioskUnlock" })
	record ProfileView(UUID id, String displayName, String colour, String avatar, HouseholdRole role,
			@Schema(description = "Absent for a profile without a login") UUID userId,
			@Schema(description = "Absent for a profile without a login") String username,
			@Schema(description = "Whether a kiosk PIN is set") boolean hasPin,
			@Schema(description = "The PIN stopped working after wrong attempts, until its owner signs in or a new one is set") boolean pinLocked,
			@Schema(description = "The person allowed their PIN to show their unshared calendars on kiosks") boolean kioskUnlock) {
	}

	@Schema(requiredProperties = { "id", "name", "discoverable", "role", "profileId", "profiles" })
	record HouseholdDetail(UUID id, String name, boolean discoverable,
			@Schema(description = "The caller's role") HouseholdRole role,
			@Schema(description = "The caller's profile") UUID profileId, List<ProfileView> profiles) {
	}

	@Schema(requiredProperties = { "id", "name", "ownerName", "member", "requested" })
	record HouseholdSearchResult(UUID id, String name, String ownerName,
			@Schema(description = "The caller already belongs to it") boolean member,
			@Schema(description = "The caller has a request waiting") boolean requested) {
	}

	@Schema(requiredProperties = { "id", "userId", "username", "displayName", "createdAt" })
	record JoinRequestView(UUID id, UUID userId, String username, String displayName, Instant createdAt) {
	}

	@Schema(requiredProperties = { "id", "householdId", "householdName", "createdAt" })
	record MyJoinRequest(UUID id, UUID householdId, String householdName, Instant createdAt) {
	}

}
