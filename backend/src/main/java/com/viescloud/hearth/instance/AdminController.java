package com.viescloud.hearth.instance;

import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import com.viescloud.hearth.identity.AccountRules;
import com.viescloud.hearth.identity.UserAccount;
import com.viescloud.hearth.identity.Users;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** Instance administration. Every path here is restricted to instance admins by the security rules. */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "admin")
class AdminController {

	private final Users users;

	private final InstanceSettings settings;

	AdminController(Users users, InstanceSettings settings) {
		this.users = users;
		this.settings = settings;
	}

	@Schema(requiredProperties = { "detectedBaseUrl", "googleClientSecretSet", "registrationEnabled" })
	record SettingsView(
			@Schema(description = "The saved public address, absent until one is saved or supplied at deployment") String baseUrl,
			@Schema(description = "The address this request arrived at, for pre-filling and for warning on a mismatch") String detectedBaseUrl,
			String googleClientId,
			@Schema(description = "Whether a client secret is stored; the secret itself is never returned") boolean googleClientSecretSet,
			boolean registrationEnabled) {
	}

	record SettingsUpdate(@Schema(description = "Empty clears the saved address") String baseUrl,
			@Schema(description = "Empty clears it") String googleClientId,
			@Schema(description = "Absent keeps the stored secret; empty clears it") String googleClientSecret,
			@NotNull(message = "Say whether registration is on or off.") Boolean registrationEnabled) {
	}

	@GetMapping("/settings")
	@Operation(operationId = "getInstanceSettings", summary = "Read the instance settings")
	SettingsView getSettings(HttpServletRequest request) {
		String detected = ServletUriComponentsBuilder.fromContextPath(request).build().toUriString();
		return new SettingsView(this.settings.baseUrl().orElse(null), detected,
				this.settings.googleClientId().orElse(null), this.settings.googleClientSecret().isPresent(),
				this.settings.registrationEnabled());
	}

	@PutMapping("/settings")
	@Operation(operationId = "updateInstanceSettings", summary = "Save the instance settings")
	SettingsView updateSettings(@Valid @RequestBody SettingsUpdate update, HttpServletRequest request) {
		this.settings.setBaseUrl(update.baseUrl());
		this.settings.setGoogleClientId(update.googleClientId());
		if (update.googleClientSecret() != null) {
			this.settings.setGoogleClientSecret(update.googleClientSecret());
		}
		this.settings.setRegistrationEnabled(update.registrationEnabled());
		return getSettings(request);
	}

	@GetMapping("/users")
	@Operation(operationId = "listUsers", summary = "All users of this instance")
	List<UserAccount> listUsers() {
		return this.users.list();
	}

	@PostMapping("/users")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createUser", summary = "Create a user directly")
	UserAccount createUser(@Valid @RequestBody NewAccountRequest account) {
		return this.users.create(account.username(), account.displayName(), account.password(), false);
	}

	record PasswordReset(@NotNull(message = AccountRules.PASSWORD_MESSAGE) String newPassword) {
	}

	@PutMapping("/users/{id}/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "resetUserPassword",
			summary = "Set a new password for a user and sign them out everywhere")
	void resetPassword(@PathVariable UUID id, @Valid @RequestBody PasswordReset reset) {
		this.users.resetPassword(id, reset.newPassword());
	}

	record AdminRole(@NotNull(message = "Say whether the user is an instance admin.") Boolean instanceAdmin) {
	}

	@PutMapping("/users/{id}/instance-admin")
	@Operation(operationId = "setInstanceAdmin",
			summary = "Grant or remove the instance admin role; the last admin cannot be removed")
	UserAccount setInstanceAdmin(@PathVariable UUID id, @Valid @RequestBody AdminRole role) {
		return this.users.setInstanceAdmin(id, role.instanceAdmin());
	}

}
