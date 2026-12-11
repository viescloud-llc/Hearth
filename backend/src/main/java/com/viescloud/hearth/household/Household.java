package com.viescloud.hearth.household;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "household")
class Household {

	@Id
	private UUID id;

	@Column(nullable = false)
	private String name;

	@Column(nullable = false)
	private boolean discoverable;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected Household() {
	}

	Household(String name) {
		this.id = UUID.randomUUID();
		this.name = name;
		this.discoverable = true;
		this.createdAt = Instant.now();
	}

	UUID getId() {
		return this.id;
	}

	String getName() {
		return this.name;
	}

	void setName(String name) {
		this.name = name;
	}

	boolean isDiscoverable() {
		return this.discoverable;
	}

	void setDiscoverable(boolean discoverable) {
		this.discoverable = discoverable;
	}

}
