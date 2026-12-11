package com.viescloud.hearth.household;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "profile")
class Profile {

	@Id
	private UUID id;

	@Column(name = "household_id", nullable = false)
	private UUID householdId;

	@Column(name = "user_id")
	private UUID userId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private HouseholdRole role;

	@Column(name = "display_name", nullable = false)
	private String displayName;

	@Column(nullable = false)
	private String colour;

	private String avatar;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected Profile() {
	}

	Profile(UUID householdId, UUID userId, HouseholdRole role, String displayName, String colour, String avatar) {
		this.id = UUID.randomUUID();
		this.householdId = householdId;
		this.userId = userId;
		this.role = role;
		this.displayName = displayName;
		this.colour = colour;
		this.avatar = avatar;
		this.createdAt = Instant.now();
	}

	UUID getId() {
		return this.id;
	}

	UUID getHouseholdId() {
		return this.householdId;
	}

	UUID getUserId() {
		return this.userId;
	}

	void setUserId(UUID userId) {
		this.userId = userId;
	}

	boolean isStandalone() {
		return this.userId == null;
	}

	HouseholdRole getRole() {
		return this.role;
	}

	void setRole(HouseholdRole role) {
		this.role = role;
	}

	String getDisplayName() {
		return this.displayName;
	}

	void setDisplayName(String displayName) {
		this.displayName = displayName;
	}

	String getColour() {
		return this.colour;
	}

	void setColour(String colour) {
		this.colour = colour;
	}

	String getAvatar() {
		return this.avatar;
	}

	void setAvatar(String avatar) {
		this.avatar = avatar;
	}

	Instant getCreatedAt() {
		return this.createdAt;
	}

}
