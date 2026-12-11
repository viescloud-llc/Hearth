package com.viescloud.hearth.identity;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/account")
@Tag(name = "account")
class AccountController {

	private final Users users;

	AccountController(Users users) {
		this.users = users;
	}

	record ChangePasswordRequest(@NotBlank(message = "Enter your current password.") String currentPassword,
			@NotNull(message = AccountRules.PASSWORD_MESSAGE) String newPassword) {
	}

	@PutMapping("/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "changeOwnPassword",
			summary = "Change the signed-in user's password and sign out their other sessions")
	void changePassword(@AuthenticationPrincipal AuthenticatedUser user,
			@Valid @RequestBody ChangePasswordRequest change, HttpServletRequest request) {
		HttpSession session = request.getSession(false);
		this.users.changePassword(user.id(), change.currentPassword(), change.newPassword(),
				(session != null) ? session.getId() : null);
	}

}
