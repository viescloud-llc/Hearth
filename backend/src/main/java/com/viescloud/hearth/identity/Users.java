package com.viescloud.hearth.identity;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import com.viescloud.hearth.web.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The identity module's interface to the rest of the application. */
@Service
public class Users {

	/** Serialises changes that depend on a count of users, across all instances of the application. */
	private static final long USER_COUNT_LOCK = 4_201_001L;

	private final UserRepository repository;

	private final PasswordEncoder passwordEncoder;

	private final JdbcTemplate jdbc;

	private final FindByIndexNameSessionRepository<? extends Session> sessions;

	/** Verified when the username is unknown, so that case takes as long as a wrong password. */
	private final String decoyHash;

	Users(UserRepository repository, PasswordEncoder passwordEncoder, JdbcTemplate jdbc,
			FindByIndexNameSessionRepository<? extends Session> sessions) {
		this.repository = repository;
		this.passwordEncoder = passwordEncoder;
		this.jdbc = jdbc;
		this.sessions = sessions;
		this.decoyHash = passwordEncoder.encode(UUID.randomUUID().toString());
	}

	public static String normaliseUsername(String username) {
		return username.strip().toLowerCase(Locale.ROOT);
	}

	@Transactional(readOnly = true)
	public boolean anyExist() {
		return this.repository.count() > 0;
	}

	@Transactional(readOnly = true)
	public Optional<UserAccount> find(UUID id) {
		return this.repository.findById(id).map(User::toAccount);
	}

	@Transactional(readOnly = true)
	public Optional<UserAccount> findByUsername(String username) {
		return this.repository.findByUsername(normaliseUsername(username)).map(User::toAccount);
	}

	@Transactional(readOnly = true)
	public List<UserAccount> list() {
		return this.repository.findAllByOrderByUsername().stream().map(User::toAccount).toList();
	}

	@Transactional(readOnly = true)
	public boolean isInstanceAdmin(UUID id) {
		return this.repository.findById(id).map(User::isInstanceAdmin).orElse(false);
	}

	/** Returns the account when the username exists and the password matches. */
	@Transactional(readOnly = true)
	public Optional<UserAccount> authenticate(String username, String password) {
		Optional<User> user = this.repository.findByUsername(normaliseUsername(username));
		String hash = user.map(User::getPasswordHash).orElse(this.decoyHash);
		boolean matches = fitsPasswordLimit(password) && this.passwordEncoder.matches(password, hash);
		return matches ? user.map(User::toAccount) : Optional.empty();
	}

	@Transactional
	public UserAccount create(String username, String displayName, String password, boolean instanceAdmin) {
		String name = normaliseUsername(username);
		if (this.repository.existsByUsername(name)) {
			throw ApiException.conflict("username-taken", "That username is already in use.");
		}
		User user = new User(name, displayName(displayName, name), encode(password), instanceAdmin);
		return this.repository.saveAndFlush(user).toAccount();
	}

	/** Creates the instance's first user as instance admin; fails if any user already exists. */
	@Transactional
	public UserAccount createFirstAdmin(String username, String displayName, String password) {
		lockUserCount();
		if (this.repository.count() > 0) {
			throw ApiException.conflict("already-set-up", "This instance has already been set up.");
		}
		return create(username, displayName, password, true);
	}

	/** Changes a user's own password and signs out their other sessions. */
	@Transactional
	public void changePassword(UUID id, String currentPassword, String newPassword, String sessionToKeep) {
		User user = require(id);
		if (!fitsPasswordLimit(currentPassword)
				|| !this.passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
			throw ApiException.badRequest("wrong-password", "The current password is not correct.");
		}
		user.setPasswordHash(encode(newPassword));
		signOut(id, sessionToKeep);
	}

	/** Sets a new password without knowing the old one and signs the user out everywhere. */
	@Transactional
	public void resetPassword(UUID id, String newPassword) {
		require(id).setPasswordHash(encode(newPassword));
		signOut(id, null);
	}

	@Transactional
	public UserAccount setInstanceAdmin(UUID id, boolean instanceAdmin) {
		lockUserCount();
		User user = require(id);
		if (user.isInstanceAdmin() && !instanceAdmin && this.repository.countByInstanceAdminTrue() <= 1) {
			throw ApiException.conflict("last-admin", "An instance needs at least one instance admin.");
		}
		user.setInstanceAdmin(instanceAdmin);
		return user.toAccount();
	}

	private void signOut(UUID id, String sessionToKeep) {
		this.sessions.findByPrincipalName(id.toString())
			.keySet()
			.stream()
			.filter(sessionId -> !sessionId.equals(sessionToKeep))
			.forEach(this.sessions::deleteById);
	}

	private User require(UUID id) {
		return this.repository.findById(id)
			.orElseThrow(() -> ApiException.notFound("no-such-user", "That user does not exist."));
	}

	private String encode(String password) {
		if (password.length() < AccountRules.PASSWORD_MIN || !fitsPasswordLimit(password)) {
			throw ApiException.badRequest("invalid", AccountRules.PASSWORD_MESSAGE);
		}
		return this.passwordEncoder.encode(password);
	}

	private static boolean fitsPasswordLimit(String password) {
		return password.getBytes(StandardCharsets.UTF_8).length <= AccountRules.PASSWORD_MAX_BYTES;
	}

	private static String displayName(String displayName, String fallback) {
		return (displayName == null || displayName.isBlank()) ? fallback : displayName.strip();
	}

	private void lockUserCount() {
		this.jdbc.query("select pg_advisory_xact_lock(?)", resultSet -> {
		}, USER_COUNT_LOCK);
	}

}
