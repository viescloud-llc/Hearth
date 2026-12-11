package com.viescloud.hearth.identity;

/** Limits on usernames and passwords, shared by every request that accepts them. */
public final class AccountRules {

	public static final String USERNAME_PATTERN = "^[A-Za-z0-9][A-Za-z0-9._-]{2,31}$";

	public static final String USERNAME_MESSAGE = "Usernames are 3 to 32 letters, digits, dots, dashes or underscores, starting with a letter or digit.";

	public static final int PASSWORD_MIN = 8;

	/** The password hash reads at most 72 bytes, so longer passwords are refused rather than cut. */
	public static final int PASSWORD_MAX_BYTES = 72;

	public static final String PASSWORD_MESSAGE = "Passwords must be 8 to 72 characters long.";

	public static final int DISPLAY_NAME_MAX = 60;

	private AccountRules() {
	}

}
