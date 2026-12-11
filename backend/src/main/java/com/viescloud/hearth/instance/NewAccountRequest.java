package com.viescloud.hearth.instance;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.viescloud.hearth.identity.AccountRules;

/** The details needed to create an account, however it is being created. */
record NewAccountRequest(
		@NotNull(message = AccountRules.USERNAME_MESSAGE) @Pattern(regexp = AccountRules.USERNAME_PATTERN,
				message = AccountRules.USERNAME_MESSAGE) String username,
		@Size(max = AccountRules.DISPLAY_NAME_MAX, message = "That name is too long.") String displayName,
		@NotNull(message = AccountRules.PASSWORD_MESSAGE) @Size(min = AccountRules.PASSWORD_MIN,
				message = AccountRules.PASSWORD_MESSAGE) String password) {
}
