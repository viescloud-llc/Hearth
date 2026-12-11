package com.viescloud.hearth.identity;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import com.viescloud.hearth.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "auth")
class AuthController {

	/** A household shares one address, so the per-address limit is looser than the per-account one. */
	private static final int ADDRESS_MAX_FAILURES = 30;

	private final Users users;

	private final SignIn signIn;

	private final AttemptLimiter limiter;

	AuthController(Users users, SignIn signIn, AttemptLimiter limiter) {
		this.users = users;
		this.signIn = signIn;
		this.limiter = limiter;
	}

	record LoginRequest(@NotBlank(message = "Enter your username.") String username,
			@NotBlank(message = "Enter your password.") String password) {
	}

	@PostMapping("/login")
	@Operation(operationId = "login", summary = "Sign in with username and password")
	UserAccount login(@Valid @RequestBody LoginRequest login, HttpServletRequest request,
			HttpServletResponse response) {
		// Limited per account and address together, so a stranger cannot lock someone out from elsewhere,
		// and per address alone, so one address cannot work through many accounts.
		String address = "login-address:" + request.getRemoteAddr();
		String pair = "login:" + Users.normaliseUsername(login.username()) + "@" + request.getRemoteAddr();
		this.limiter.check(pair);
		this.limiter.check(address, ADDRESS_MAX_FAILURES);
		UserAccount account = this.users.authenticate(login.username(), login.password()).orElse(null);
		if (account == null) {
			this.limiter.recordFailure(pair);
			this.limiter.recordFailure(address);
			throw new ApiException(HttpStatus.UNAUTHORIZED, "bad-credentials",
					"The username or password is not correct.");
		}
		this.limiter.recordSuccess(pair);
		this.signIn.signIn(account, request, response);
		return account;
	}

	@GetMapping("/me")
	@Operation(operationId = "getCurrentUser", summary = "The signed-in user")
	UserAccount me(@AuthenticationPrincipal AuthenticatedUser user) {
		return this.users.find(user.id())
			.orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "signed-out", "You are signed out."));
	}

	/** Handled by the security filter chain; declared here so it appears in the API description. */
	@PostMapping("/logout")
	@Operation(operationId = "logout", summary = "Sign out")
	void logout() {
	}

}
