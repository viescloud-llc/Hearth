package com.viescloud.hearth.household;

import java.util.UUID;

import com.viescloud.hearth.identity.UserSignedIn;
import com.viescloud.hearth.web.ApiException;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kiosk PINs. A PIN belongs to a profile, so someone in two households has one in each. It is short
 * and typed on a shared screen, so it is guarded by a strict attempt limit: after a few wrong tries
 * it stops working until its owner signs in fully or a new PIN is set.
 */
@Service
public class ProfilePins {

	public static final int MAX_FAILURES = 5;

	private static final String PIN_PATTERN = "\\d{4,8}";

	public enum Verification {

		/** The PIN is right. */
		OK,
		/** The PIN is wrong; more attempts remain. */
		WRONG,
		/** Too many wrong attempts, now or earlier: the PIN does not work until it is cleared. */
		LOCKED,
		/** The profile has no PIN. */
		NO_PIN

	}

	/** @param kioskUnlock the person allowed their PIN to show their unshared calendars on kiosks */
	public record Status(boolean hasPin, boolean locked, boolean kioskUnlock) {
	}

	private final JdbcTemplate jdbc;

	private final ProfileRepository profiles;

	private final PasswordEncoder encoder;

	ProfilePins(JdbcTemplate jdbc, ProfileRepository profiles, PasswordEncoder encoder) {
		this.jdbc = jdbc;
		this.profiles = profiles;
		this.encoder = encoder;
	}

	public Status status(UUID profileId) {
		return this.jdbc
			.query("select pin_hash is not null as has_pin, pin_locked, kiosk_unlock from profile where id = ?",
					(row, index) -> new Status(row.getBoolean("has_pin"), row.getBoolean("pin_locked"),
							row.getBoolean("kiosk_unlock")),
					profileId)
			.stream()
			.findFirst()
			.orElse(new Status(false, false, false));
	}

	/**
	 * Checks a PIN typed on a kiosk, counting wrong attempts. The row is locked while checking, so
	 * guesses made in parallel are counted one by one. It commits on its own: a wrong attempt must
	 * stay counted even though the caller goes on to fail and roll its own work back.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public Verification verify(UUID profileId, String pin) {
		var rows = this.jdbc.queryForList("select pin_hash, pin_failures, pin_locked from profile where id = ? for update",
				profileId);
		if (rows.isEmpty() || rows.get(0).get("pin_hash") == null) {
			return Verification.NO_PIN;
		}
		if ((Boolean) rows.get(0).get("pin_locked")) {
			return Verification.LOCKED;
		}
		if (pin != null && pin.matches(PIN_PATTERN) && this.encoder.matches(pin, (String) rows.get(0).get("pin_hash"))) {
			this.jdbc.update("update profile set pin_failures = 0 where id = ?", profileId);
			return Verification.OK;
		}
		int failures = (Integer) rows.get(0).get("pin_failures") + 1;
		boolean locked = failures >= MAX_FAILURES;
		this.jdbc.update("update profile set pin_failures = ?, pin_locked = ? where id = ?", failures, locked, profileId);
		return locked ? Verification.LOCKED : Verification.WRONG;
	}

	/** Sets or changes a PIN. People set their own; managers set those of profiles without a login. */
	@Transactional
	void set(UUID householdId, UUID actorUserId, UUID profileId, String pin) {
		Profile profile = editable(householdId, actorUserId, profileId);
		if (pin == null || !pin.matches(PIN_PATTERN)) {
			throw ApiException.badRequest("invalid-pin", "A PIN is 4 to 8 digits.");
		}
		this.jdbc.update("update profile set pin_hash = ?, pin_failures = 0, pin_locked = false where id = ?",
				this.encoder.encode(pin), profile.getId());
	}

	/** Removes a PIN, and with it the permission to unlock on kiosks. */
	@Transactional
	void remove(UUID householdId, UUID actorUserId, UUID profileId) {
		Profile profile = editable(householdId, actorUserId, profileId);
		this.jdbc.update(
				"update profile set pin_hash = null, pin_failures = 0, pin_locked = false, kiosk_unlock = false where id = ?",
				profile.getId());
	}

	/** A person decides for themselves whether their PIN may show their unshared calendars on kiosks. */
	@Transactional
	void setKioskUnlock(UUID householdId, UUID actorUserId, UUID profileId, boolean enabled) {
		Profile profile = this.profiles.findByIdAndHouseholdId(profileId, householdId)
			.filter(candidate -> actorUserId.equals(candidate.getUserId()))
			.orElseThrow(() -> ApiException.forbidden("not-your-profile", "Only you can decide this for your own profile."));
		if (enabled && !status(profile.getId()).hasPin()) {
			throw ApiException.conflict("no-pin", "Set a PIN first.");
		}
		this.jdbc.update("update profile set kiosk_unlock = ? where id = ?", enabled, profile.getId());
	}

	/** A full sign-in proves who the person is, so it restores a PIN that wrong guesses had locked. */
	@EventListener
	@Transactional
	void onUserSignedIn(UserSignedIn event) {
		this.jdbc.update("update profile set pin_failures = 0, pin_locked = false where user_id = ?", event.userId());
	}

	private Profile editable(UUID householdId, UUID actorUserId, UUID profileId) {
		Profile actor = this.profiles.findByHouseholdIdAndUserId(householdId, actorUserId)
			.orElseThrow(() -> ApiException.notFound("no-such-household", "That household does not exist."));
		Profile profile = this.profiles.findByIdAndHouseholdId(profileId, householdId)
			.orElseThrow(() -> ApiException.notFound("no-such-profile", "That profile does not exist."));
		boolean own = profile.getId().equals(actor.getId());
		if (!own && !(profile.isStandalone() && actor.getRole().canManage())) {
			throw ApiException.forbidden("not-your-profile", "You cannot change that profile's PIN.");
		}
		return profile;
	}

}
