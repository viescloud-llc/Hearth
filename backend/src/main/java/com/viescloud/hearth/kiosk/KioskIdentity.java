package com.viescloud.hearth.kiosk;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import com.viescloud.hearth.calendar.CalendarAccess;
import com.viescloud.hearth.calendar.CalendarAccess.Level;
import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.household.Households.ProfileSummary;
import com.viescloud.hearth.household.ProfilePins;
import com.viescloud.hearth.household.ProfilePins.Verification;
import com.viescloud.hearth.kiosk.Kiosks.Device;
import com.viescloud.hearth.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Who are you?" on a kiosk. Identifying has two tiers. Picking a profile (with its PIN, if it has
 * one) attributes changes to that person. If the person has opted in, their PIN additionally
 * unlocks their own unshared calendars on that device, for a shorter time. Either way the
 * identification ends by itself after a period of inactivity.
 */
@Service
class KioskIdentity {

	@Schema(name = "KioskProfile", requiredProperties = { "id", "displayName", "colour", "hasPin", "canUnlock" })
	record ProfileChoice(UUID id, String displayName, String colour, String avatar,
			@Schema(description = "Picking this profile asks for its PIN") boolean hasPin,
			@Schema(description = "The person allowed their PIN to show their own calendars here") boolean canUnlock) {
	}

	@Schema(name = "KioskActingProfile", requiredProperties = { "profileId", "displayName", "colour", "unlocked", "expiresAt" })
	record Acting(UUID profileId, String displayName, String colour, String avatar,
			@Schema(description = "Whether the person's own unshared calendars are showing") boolean unlocked,
			@Schema(description = "When the identification ends unless there is activity before then") Instant expiresAt) {
	}

	private final JdbcTemplate jdbc;

	private final Households households;

	private final ProfilePins pins;

	private final CalendarAccess access;

	private final Duration attributionTimeout;

	private final Duration unlockTimeout;

	KioskIdentity(JdbcTemplate jdbc, Households households, ProfilePins pins, CalendarAccess access,
			@Value("${hearth.kiosk.attribution-timeout:PT5M}") Duration attributionTimeout,
			@Value("${hearth.kiosk.unlock-timeout:PT2M}") Duration unlockTimeout) {
		this.jdbc = jdbc;
		this.households = households;
		this.pins = pins;
		this.access = access;
		this.attributionTimeout = attributionTimeout;
		this.unlockTimeout = unlockTimeout;
	}

	/** The household's profiles, for the picker. */
	List<ProfileChoice> choices(Device device) {
		return this.households.profilesOf(device.householdId()).stream().map(profile -> {
			ProfilePins.Status pin = this.pins.status(profile.id());
			return new ProfileChoice(profile.id(), profile.displayName(), profile.colour(), profile.avatar(),
					pin.hasPin(), pin.hasPin() && pin.kioskUnlock() && profile.userId() != null);
		}).toList();
	}

	Optional<Acting> acting(Device device) {
		if (device.actingProfileId() == null) {
			return Optional.empty();
		}
		return this.households.profile(device.actingProfileId())
			.map(profile -> new Acting(profile.id(), profile.displayName(), profile.colour(), profile.avatar(),
					device.actingUnlocked(), device.actingExpiresAt()));
	}

	/**
	 * Identifies someone on the device.
	 * @param pin required when the profile has one
	 * @param unlock also show the person's own calendars; needs their opt-in and their PIN
	 */
	@Transactional
	Acting identify(Device device, UUID profileId, String pin, boolean unlock) {
		ProfileSummary profile = this.households.profile(profileId)
			.filter(candidate -> candidate.householdId().equals(device.householdId()))
			.orElseThrow(() -> ApiException.notFound("no-such-profile", "That profile is not in this household."));
		ProfilePins.Status status = this.pins.status(profileId);
		if (unlock && !(status.hasPin() && status.kioskUnlock() && profile.userId() != null)) {
			throw ApiException.forbidden("unlock-not-allowed",
					"This person has not allowed their own calendars to be shown on kiosks.");
		}
		if (status.hasPin()) {
			Verification result = this.pins.verify(profileId, pin);
			if (result == Verification.LOCKED) {
				throw new ApiException(HttpStatus.LOCKED, "pin-locked",
						"This PIN has stopped working after too many wrong attempts. It works again once "
								+ profile.displayName() + " signs in to Hearth with their password.");
			}
			if (result != Verification.OK) {
				throw ApiException.forbidden("wrong-pin", "That PIN is not correct.");
			}
		}
		Instant expires = Instant.now().plus(unlock ? this.unlockTimeout : this.attributionTimeout);
		this.jdbc.update(
				"update kiosk_device set acting_profile_id = ?, acting_unlocked = ?, acting_expires_at = ? where id = ?",
				profileId, unlock, Timestamp.from(expires), device.id());
		return new Acting(profile.id(), profile.displayName(), profile.colour(), profile.avatar(), unlock, expires);
	}

	/** Someone is using the screen: the identification lasts a full period from now. */
	@Transactional
	Optional<Acting> activity(Device device) {
		if (device.actingProfileId() == null) {
			return Optional.empty();
		}
		Instant expires = Instant.now().plus(device.actingUnlocked() ? this.unlockTimeout : this.attributionTimeout);
		this.jdbc.update("update kiosk_device set acting_expires_at = ? where id = ?", Timestamp.from(expires),
				device.id());
		return acting(device).map(acting -> new Acting(acting.profileId(), acting.displayName(), acting.colour(),
				acting.avatar(), acting.unlocked(), expires));
	}

	/** "Lock now": the person stays identified, but their own calendars are put away. */
	@Transactional
	void lock(Device device) {
		this.jdbc.update("update kiosk_device set acting_unlocked = false where id = ?", device.id());
	}

	@Transactional
	void signOut(Device device) {
		this.jdbc.update(
				"update kiosk_device set acting_profile_id = null, acting_unlocked = false, acting_expires_at = null where id = ?",
				device.id());
	}

	/** The user whose own calendars are unlocked on the device right now, if any. */
	Optional<UUID> unlockedUser(Device device) {
		if (!device.actingUnlocked() || device.actingProfileId() == null) {
			return Optional.empty();
		}
		// Checked every time, so switching the permission off or removing the PIN ends it at once.
		ProfilePins.Status status = this.pins.status(device.actingProfileId());
		if (!status.hasPin() || !status.kioskUnlock() || status.locked()) {
			return Optional.empty();
		}
		return this.households.profile(device.actingProfileId()).map(ProfileSummary::userId);
	}

	/**
	 * What may be done with a calendar from this device right now: what the household was given, plus
	 * the identified person's own calendars while unlocked, and never more than the device's link allows.
	 */
	Level level(Device device, UUID calendarId) {
		Level level = this.access.levelForHousehold(device.householdId(), calendarId);
		Optional<UUID> unlocked = unlockedUser(device);
		if (unlocked.isPresent()) {
			level = level.atLeast(this.access.levelForOwn(unlocked.get(), calendarId));
		}
		return level.atMost(device.permission().ceiling());
	}

}
