package com.viescloud.hearth.kiosk;

import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.viescloud.hearth.identity.AuthenticatedUser;
import com.viescloud.hearth.kiosk.Kiosks.CreatedLink;
import com.viescloud.hearth.kiosk.Kiosks.LinkView;
import com.viescloud.hearth.kiosk.Kiosks.Permission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Kiosk links and devices of a household, for its owner and maintainers. */
@RestController
@RequestMapping("/api/households/{householdId}")
@Tag(name = "kiosk-management")
class KioskManagementController {

	private final Kiosks kiosks;

	KioskManagementController(Kiosks kiosks) {
		this.kiosks = kiosks;
	}

	record NewLink(@NotBlank(message = "Give the link a name, such as where the screen is.") @Size(max = 60,
			message = "That name is too long.") String name,
			@NotNull(message = "Choose view only, or view and change.") Permission permission) {
	}

	@GetMapping("/kiosk-links")
	@Operation(operationId = "listKioskLinks", summary = "The household's kiosk links and the devices paired through each")
	List<LinkView> list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId) {
		return this.kiosks.listLinks(householdId, user.id());
	}

	@PostMapping("/kiosk-links")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createKioskLink",
			summary = "Create a kiosk link for the family view; its secret is returned only this once")
	CreatedLink create(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@Valid @RequestBody NewLink body) {
		return this.kiosks.createLink(householdId, user.id(), body.name(), body.permission());
	}

	@DeleteMapping("/kiosk-links/{linkId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "revokeKioskLink", summary = "Revoke a link and every device paired through it")
	void revoke(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID linkId) {
		this.kiosks.revokeLink(householdId, user.id(), linkId);
	}

	@PostMapping("/kiosk-devices/{deviceId}/approval")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "approveKioskDevice", summary = "Approve a device that is waiting after using a link")
	void approve(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID deviceId) {
		this.kiosks.approveDevice(householdId, user.id(), deviceId);
	}

	@DeleteMapping("/kiosk-devices/{deviceId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "revokeKioskDevice", summary = "Revoke one paired or waiting device")
	void revokeDevice(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@PathVariable UUID deviceId) {
		this.kiosks.revokeDevice(householdId, user.id(), deviceId);
	}

}
