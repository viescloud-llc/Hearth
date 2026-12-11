package com.viescloud.hearth.identity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "app_user")
class User {

	@Id
	private UUID id;

	@Column(nullable = false, unique = true)
	private String username;

	@Column(name = "display_name", nullable = false)
	private String displayName;

	@Column(name = "password_hash", nullable = false)
	private String passwordHash;

	@Column(name = "instance_admin", nullable = false)
	private boolean instanceAdmin;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "password_changed_at", nullable = false)
	private Instant passwordChangedAt;

	protected User() {
	}

	User(String username, String displayName, String passwordHash, boolean instanceAdmin) {
		this.id = UUID.randomUUID();
		this.username = username;
		this.displayName = displayName;
		this.passwordHash = passwordHash;
		this.instanceAdmin = instanceAdmin;
		this.createdAt = Instant.now();
		this.passwordChangedAt = this.createdAt;
	}

	UUID getId() {
		return this.id;
	}

	String getPasswordHash() {
		return this.passwordHash;
	}

	boolean isInstanceAdmin() {
		return this.instanceAdmin;
	}

	void setInstanceAdmin(boolean instanceAdmin) {
		this.instanceAdmin = instanceAdmin;
	}

	void setPasswordHash(String passwordHash) {
		this.passwordHash = passwordHash;
		this.passwordChangedAt = Instant.now();
	}

	UserAccount toAccount() {
		return new UserAccount(this.id, this.username, this.displayName, this.instanceAdmin);
	}

}
