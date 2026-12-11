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
@Table(name = "join_request")
class JoinRequest {

	enum State {

		PENDING, ACCEPTED, DECLINED

	}

	@Id
	private UUID id;

	@Column(name = "household_id", nullable = false)
	private UUID householdId;

	@Column(name = "user_id", nullable = false)
	private UUID userId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private State state;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "decided_at")
	private Instant decidedAt;

	protected JoinRequest() {
	}

	JoinRequest(UUID householdId, UUID userId) {
		this.id = UUID.randomUUID();
		this.householdId = householdId;
		this.userId = userId;
		this.state = State.PENDING;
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

	Instant getCreatedAt() {
		return this.createdAt;
	}

	void decide(State decision) {
		this.state = decision;
		this.decidedAt = Instant.now();
	}

}
