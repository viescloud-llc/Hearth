package com.viescloud.hearth.kiosk;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import com.viescloud.hearth.calendar.CalendarAccess.Level;
import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.web.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kiosk links and the devices paired through them. A link's token and a device's token are bearer
 * credentials: long, random, shown once, and stored only as hashes.
 */
@Service
public class Kiosks {

	public enum Permission {

		READ, WRITE;

		/** The most a device with this permission may do with any calendar. */
		public Level ceiling() {
			return (this == WRITE) ? Level.WRITE : Level.READ;
		}

	}

	public enum DeviceState {

		PENDING, APPROVED, REVOKED

	}

	/**
	 * A paired device as the kiosk API sees it on each request.
	 * @param actingProfileId the profile identified on it right now, if any and not yet timed out
	 * @param actingUnlocked whether that person's PIN also unlocked their own calendars
	 */
	public record Device(UUID id, UUID linkId, UUID householdId, String name, Permission permission,
			DeviceState state, UUID actingProfileId, boolean actingUnlocked, Instant actingExpiresAt) {
	}

	/** Published when a device may no longer use its session, so open connections can be closed. */
	public record DeviceRevoked(UUID deviceId) {
	}

	/** Published when a device waiting for approval was approved. */
	public record DeviceApproved(UUID deviceId) {
	}

	@Schema(name = "KioskDevice", requiredProperties = { "id", "name", "state", "createdAt" })
	record DeviceView(UUID id, String name, DeviceState state, Instant createdAt, Instant lastSeenAt) {
	}

	@Schema(name = "KioskLink", requiredProperties = { "id", "name", "permission", "createdAt", "devices" })
	record LinkView(UUID id, String name, Permission permission, Instant createdAt, List<DeviceView> devices) {
	}

	@Schema(name = "CreatedKioskLink", requiredProperties = { "link", "token" })
	record CreatedLink(LinkView link,
			@Schema(description = "The secret part of the link, shown this once: open /k/{token} on the device") String token) {
	}

	/** @param deviceToken the secret the device keeps, to be set as its cookie */
	record Pairing(Device device, String deviceToken) {
	}

	private final JdbcTemplate jdbc;

	private final Households households;

	private final ApplicationEventPublisher events;

	private final SecureRandom random = new SecureRandom();

	Kiosks(JdbcTemplate jdbc, Households households, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.households = households;
		this.events = events;
	}

	// ---- Managed by the household's owner and maintainers

	@Transactional
	CreatedLink createLink(UUID householdId, UUID userId, String name, Permission permission) {
		this.households.requireManager(householdId, userId);
		UUID id = UUID.randomUUID();
		String token = newToken();
		this.jdbc.update(
				"insert into kiosk_link (id, household_id, name, token_hash, permission, created_by) values (?, ?, ?, ?, ?, ?)",
				id, householdId, name.strip(), hash(token), permission.name(), userId);
		return new CreatedLink(links(householdId).stream().filter(link -> link.id().equals(id)).findFirst().orElseThrow(),
				token);
	}

	@Transactional(readOnly = true)
	List<LinkView> listLinks(UUID householdId, UUID userId) {
		this.households.requireManager(householdId, userId);
		return links(householdId);
	}

	/** Revokes a link and every device paired through it. */
	@Transactional
	void revokeLink(UUID householdId, UUID userId, UUID linkId) {
		this.households.requireManager(householdId, userId);
		int changed = this.jdbc.update(
				"update kiosk_link set revoked = true where id = ? and household_id = ? and not revoked", linkId,
				householdId);
		if (changed == 0) {
			throw ApiException.notFound("no-such-link", "That kiosk link does not exist.");
		}
		List<UUID> devices = this.jdbc.queryForList(
				"update kiosk_device set state = 'REVOKED' where link_id = ? and state <> 'REVOKED' returning id",
				UUID.class, linkId);
		devices.forEach(device -> this.events.publishEvent(new DeviceRevoked(device)));
	}

	@Transactional
	void approveDevice(UUID householdId, UUID userId, UUID deviceId) {
		this.households.requireManager(householdId, userId);
		setDeviceState(householdId, deviceId, DeviceState.APPROVED, "PENDING");
		this.events.publishEvent(new DeviceApproved(deviceId));
	}

	@Transactional
	void revokeDevice(UUID householdId, UUID userId, UUID deviceId) {
		this.households.requireManager(householdId, userId);
		setDeviceState(householdId, deviceId, DeviceState.REVOKED, "PENDING', 'APPROVED");
		this.events.publishEvent(new DeviceRevoked(deviceId));
	}

	private void setDeviceState(UUID householdId, UUID deviceId, DeviceState state, String from) {
		int changed = this.jdbc.update("update kiosk_device d set state = ? from kiosk_link l where d.link_id = l.id "
				+ "and d.id = ? and l.household_id = ? and d.state in ('" + from + "')", state.name(), deviceId,
				householdId);
		if (changed == 0) {
			throw ApiException.notFound("no-such-device", "That device does not exist or is not in that state.");
		}
	}

	private List<LinkView> links(UUID householdId) {
		return this.jdbc.query(
				"select id, name, permission, created_at from kiosk_link where household_id = ? and not revoked order by created_at",
				(row, index) -> {
					UUID linkId = row.getObject("id", UUID.class);
					List<DeviceView> devices = this.jdbc.query(
							"select id, name, state, created_at, last_seen_at from kiosk_device where link_id = ? and state <> 'REVOKED' order by created_at",
							(device, i) -> new DeviceView(device.getObject("id", UUID.class), device.getString("name"),
									DeviceState.valueOf(device.getString("state")),
									device.getTimestamp("created_at").toInstant(),
									(device.getTimestamp("last_seen_at") != null)
											? device.getTimestamp("last_seen_at").toInstant() : null),
							linkId);
					return new LinkView(linkId, row.getString("name"), Permission.valueOf(row.getString("permission")),
							row.getTimestamp("created_at").toInstant(), devices);
				}, householdId);
	}

	// ---- Used by devices

	/**
	 * Pairs the calling device through a link. The first device of a link is approved at once; any
	 * later one waits until an owner or maintainer approves it, so a link that leaks pairs nothing by
	 * itself. A device that is already paired through this link keeps its pairing.
	 * @param existingDeviceToken the token the device already holds, if any
	 * @return the pairing, or nothing when the link is unknown or revoked
	 */
	@Transactional
	Optional<Pairing> pair(String linkToken, String existingDeviceToken) {
		List<UUID> found = this.jdbc.queryForList(
				"select id from kiosk_link where token_hash = ? and not revoked for update", UUID.class,
				hash(linkToken));
		if (found.isEmpty()) {
			return Optional.empty();
		}
		UUID linkId = found.get(0);
		if (existingDeviceToken != null) {
			Optional<Device> existing = device(existingDeviceToken).filter(device -> device.linkId().equals(linkId));
			if (existing.isPresent()) {
				return Optional.of(new Pairing(existing.get(), existingDeviceToken));
			}
		}
		int earlier = this.jdbc.queryForObject("select count(*) from kiosk_device where link_id = ?", Integer.class,
				linkId);
		String token = newToken();
		UUID id = UUID.randomUUID();
		this.jdbc.update("insert into kiosk_device (id, link_id, name, token_hash, state) values (?, ?, ?, ?, ?)", id,
				linkId, "Screen " + (earlier + 1), hash(token),
				((earlier == 0) ? DeviceState.APPROVED : DeviceState.PENDING).name());
		return Optional.of(new Pairing(device(token).orElseThrow(), token));
	}

	/** The device holding this token, unless it or its link has been revoked. */
	@Transactional(readOnly = true)
	public Optional<Device> device(String deviceToken) {
		if (deviceToken == null || deviceToken.isBlank()) {
			return Optional.empty();
		}
		return this.jdbc.query("""
				select d.id, d.link_id, l.household_id, d.name, l.permission, d.state,
				    d.acting_profile_id, d.acting_unlocked, d.acting_expires_at,
				    (d.acting_expires_at is not null and d.acting_expires_at > now()) as acting_current
				from kiosk_device d join kiosk_link l on l.id = d.link_id
				where d.token_hash = ? and d.state <> 'REVOKED' and not l.revoked
				""", (row, index) -> {
			// Someone identified earlier counts only until their period of inactivity has run out.
			boolean current = row.getBoolean("acting_current") && row.getObject("acting_profile_id") != null;
			return new Device(row.getObject("id", UUID.class), row.getObject("link_id", UUID.class),
					row.getObject("household_id", UUID.class), row.getString("name"),
					Permission.valueOf(row.getString("permission")), DeviceState.valueOf(row.getString("state")),
					current ? row.getObject("acting_profile_id", UUID.class) : null,
					current && row.getBoolean("acting_unlocked"),
					current ? row.getTimestamp("acting_expires_at").toInstant() : null);
		}, hash(deviceToken))
			.stream()
			.findFirst();
	}

	/** Records that the device is in use, at most once a minute. */
	@Transactional
	void seen(UUID deviceId) {
		this.jdbc.update(
				"update kiosk_device set last_seen_at = now() where id = ? and (last_seen_at is null or last_seen_at < now() - interval '1 minute')",
				deviceId);
	}

	private String newToken() {
		byte[] bytes = new byte[32];
		this.random.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	/** Tokens are 256 random bits, so a plain fast hash is enough to keep the stored form useless to a reader. */
	private static String hash(String token) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
