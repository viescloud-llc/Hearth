package com.viescloud.hearth.instance;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import com.viescloud.hearth.identity.AttemptLimiter;
import com.viescloud.hearth.identity.SignIn;
import com.viescloud.hearth.identity.UserAccount;
import com.viescloud.hearth.identity.Users;
import com.viescloud.hearth.web.ApiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** What can be done without signing in: read the instance's status, set it up, register. */
@RestController
@RequestMapping("/api")
@Tag(name = "instance")
class PublicController {

	private final Users users;

	private final InstanceSettings settings;

	private final SetupCode setupCode;

	private final SignIn signIn;

	private final AttemptLimiter limiter;

	private final String version;

	PublicController(Users users, InstanceSettings settings, SetupCode setupCode, SignIn signIn,
			AttemptLimiter limiter, ObjectProvider<BuildProperties> buildProperties) {
		this.users = users;
		this.settings = settings;
		this.setupCode = setupCode;
		this.signIn = signIn;
		this.limiter = limiter;
		BuildProperties build = buildProperties.getIfAvailable();
		this.version = (build != null) ? build.getVersion() : "dev";
	}

	@Schema(requiredProperties = { "name", "version", "setupRequired", "registrationEnabled", "googleConfigured" })
	record InstanceStatus(String name, String version, boolean setupRequired, boolean registrationEnabled,
			@Schema(description = "Whether the instance admin has entered what is needed to connect Google accounts") boolean googleConfigured) {
	}

	@GetMapping("/status")
	@Operation(operationId = "getStatus", summary = "Basic facts about this instance, readable without signing in")
	InstanceStatus getStatus() {
		boolean setupRequired = !this.users.anyExist();
		return new InstanceStatus("Hearth", this.version, setupRequired,
				!setupRequired && this.settings.registrationEnabled(), this.settings.googleConfigured());
	}

	record SetupRequest(@NotBlank(message = "Enter the setup code from the server log.") String setupCode,
			@Valid NewAccountRequest account) {
	}

	@PostMapping("/setup")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "completeSetup",
			summary = "First run only: create the first user, who becomes instance admin, and sign them in")
	UserAccount completeSetup(@Valid @RequestBody SetupRequest setup, HttpServletRequest request,
			HttpServletResponse response) {
		if (setup.account() == null) {
			throw ApiException.badRequest("invalid", "Enter the account details.");
		}
		if (this.users.anyExist()) {
			throw ApiException.conflict("already-set-up", "This instance has already been set up.");
		}
		String limiterKey = "setup:" + request.getRemoteAddr();
		this.limiter.check(limiterKey);
		if (!this.setupCode.matches(setup.setupCode())) {
			this.limiter.recordFailure(limiterKey);
			throw ApiException.forbidden("wrong-setup-code", "That setup code is not correct.");
		}
		NewAccountRequest account = setup.account();
		UserAccount created = this.users.createFirstAdmin(account.username(), account.displayName(),
				account.password());
		this.limiter.recordSuccess(limiterKey);
		this.signIn.signIn(created, request, response);
		return created;
	}

	@PostMapping("/auth/register")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "register",
			summary = "Create one's own account and sign in; available only while local registration is on")
	UserAccount register(@Valid @RequestBody NewAccountRequest account, HttpServletRequest request,
			HttpServletResponse response) {
		if (!this.users.anyExist() || !this.settings.registrationEnabled()) {
			throw ApiException.forbidden("registration-closed", "Registration is closed on this instance.");
		}
		UserAccount created = this.users.create(account.username(), account.displayName(), account.password(),
				false);
		this.signIn.signIn(created, request, response);
		return created;
	}

}
