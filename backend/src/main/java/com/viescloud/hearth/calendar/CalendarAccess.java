package com.viescloud.hearth.calendar;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import com.viescloud.hearth.calendar.CalendarProvider.Access;
import com.viescloud.hearth.calendar.CalendarStore.StoredCalendar;
import com.viescloud.hearth.connection.Connection;
import com.viescloud.hearth.connection.Connections;
import com.viescloud.hearth.connection.Share;
import com.viescloud.hearth.connection.SharePermission;
import com.viescloud.hearth.connection.Shares;
import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.web.ApiException;
import org.springframework.stereotype.Service;

/**
 * The single answer to "what may this person do with this calendar". Every read and write of
 * calendar data goes through it, so a calendar that is not shared cannot be reached by any route.
 */
@Service
public class CalendarAccess {

	public enum Level {

		NONE, READ, WRITE;

		/** The higher of two levels: what is allowed when either allows it. */
		public Level atLeast(Level other) {
			return (other.ordinal() > ordinal()) ? other : this;
		}

		/** The lower of two levels: what is allowed when both must allow it. */
		public Level atMost(Level ceiling) {
			return (ceiling.ordinal() < ordinal()) ? ceiling : this;
		}

		public boolean canRead() {
			return this != NONE;
		}

		public boolean canWrite() {
			return this == WRITE;
		}

	}

	private final CalendarStore store;

	private final Connections connections;

	private final Shares shares;

	private final Households households;

	CalendarAccess(CalendarStore store, Connections connections, Shares shares, Households households) {
		this.store = store;
		this.connections = connections;
		this.shares = shares;
		this.households = households;
	}

	/**
	 * What the user may do with the calendar: everything the provider allows when they manage its
	 * connection, otherwise the most that any of their households has been granted, and never more
	 * than the connected account itself may do at the provider.
	 */
	public Level levelFor(UUID userId, UUID calendarId) {
		Optional<StoredCalendar> calendar = this.store.find(calendarId);
		if (calendar.isEmpty()) {
			return Level.NONE;
		}
		Level ceiling = (calendar.get().access() == Access.READER) ? Level.READ : Level.WRITE;
		Optional<Connection> connection = this.connections.find(calendar.get().connectionId());
		if (connection.isPresent() && this.connections.canManage(connection.get(), userId)) {
			return ceiling;
		}
		Level granted = Level.NONE;
		for (Share share : this.shares.ofResource(calendarId)) {
			if (this.households.membership(share.householdId(), userId).isPresent()) {
				Level level = (share.permission() == SharePermission.WRITE) ? Level.WRITE : Level.READ;
				granted = (level.ordinal() > granted.ordinal()) ? level : granted;
			}
		}
		return (granted.ordinal() > ceiling.ordinal()) ? ceiling : granted;
	}

	/** The person a calendar is shown as belonging to, for colouring and filtering. */
	@Schema(name = "CalendarPerson", requiredProperties = { "profileId", "name", "colour" })
	public record Person(UUID profileId, String name, String colour, String avatar) {
	}

	/** A calendar someone can put in a view, and what they may do with it. */
	@Schema(requiredProperties = { "id", "name", "level", "own" })
	public record AvailableCalendar(UUID id, String name, String colour, String timeZone,
			@Schema(description = "READ or WRITE: what the viewer may do with its events") Level level,
			@Schema(description = "From the viewer's own connection, as opposed to shared with one of their households") boolean own,
			UUID householdId, String householdName,
			@Schema(description = "Whom the calendar is about in that household: the tagged profile, else whoever shares it") Person person) {
	}

	/**
	 * Everything the user could show in a personal view: the calendars of their own connections, then
	 * the calendars shared with each household they belong to. A calendar appears once.
	 */
	public List<AvailableCalendar> availableTo(UUID userId) {
		Map<UUID, AvailableCalendar> available = new LinkedHashMap<>();
		for (Connection connection : this.connections.ownedBy(userId)) {
			for (StoredCalendar calendar : this.store.calendarsOf(connection.id())) {
				available.put(calendar.id(), new AvailableCalendar(calendar.id(), calendar.name(), calendar.colour(),
						calendar.timeZone(), ceiling(calendar), true, null, null, null));
			}
		}
		for (Households.Membership membership : this.households.membershipsOf(userId)) {
			for (AvailableCalendar calendar : sharedWith(membership.householdId())) {
				available.putIfAbsent(calendar.id(), calendar);
			}
		}
		return List.copyOf(available.values());
	}

	/** The calendars shared with a household, as its members may use them. */
	public List<AvailableCalendar> sharedWith(UUID householdId) {
		String householdName = this.households.nameOf(householdId).orElse(null);
		List<AvailableCalendar> shared = new ArrayList<>();
		for (Share share : this.shares.withHousehold(householdId)) {
			StoredCalendar calendar = this.store.find(share.resourceId()).orElse(null);
			Connection connection = this.connections.find(share.connectionId()).orElse(null);
			if (calendar == null || connection == null) {
				continue;
			}
			Level level = (share.permission() == SharePermission.WRITE) ? ceiling(calendar) : Level.READ;
			UUID personId = share.taggedProfileId();
			if (personId == null && !connection.householdOwned()) {
				personId = this.households.membership(householdId, connection.ownerUserId())
					.map(Households.Membership::profileId)
					.orElse(null);
			}
			Person person = (personId == null) ? null
					: this.households.profile(personId)
						.map(profile -> new Person(profile.id(), profile.displayName(), profile.colour(),
								profile.avatar()))
						.orElse(null);
			shared.add(new AvailableCalendar(calendar.id(), calendar.name(), calendar.colour(), calendar.timeZone(),
					level, false, householdId, householdName, person));
		}
		return shared;
	}

	private static Level ceiling(StoredCalendar calendar) {
		return (calendar.access() == Access.READER) ? Level.READ : Level.WRITE;
	}

	/**
	 * What a household as a whole may do with a calendar: what it was shared for, and never more than
	 * the connected account may do at the provider. This is what a family view and a kiosk go by.
	 */
	public Level levelForHousehold(UUID householdId, UUID calendarId) {
		Optional<StoredCalendar> calendar = this.store.find(calendarId);
		if (calendar.isEmpty()) {
			return Level.NONE;
		}
		return this.shares.ofResource(calendarId)
			.stream()
			.filter(share -> share.householdId().equals(householdId))
			.findFirst()
			.map(share -> (share.permission() == SharePermission.WRITE) ? ceiling(calendar.get()) : Level.READ)
			.orElse(Level.NONE);
	}

	/**
	 * What a person may do with a calendar purely because it comes from their own connection. This is
	 * what unlocking on a kiosk adds: their own calendars, not what other households share with them.
	 */
	public Level levelForOwn(UUID userId, UUID calendarId) {
		Optional<StoredCalendar> calendar = this.store.find(calendarId);
		if (calendar.isEmpty()) {
			return Level.NONE;
		}
		boolean own = this.connections.find(calendar.get().connectionId())
			.map(connection -> !connection.householdOwned() && connection.ownerUserId().equals(userId))
			.orElse(false);
		return own ? ceiling(calendar.get()) : Level.NONE;
	}

	/** The households a calendar is shared with. */
	public List<UUID> householdsSeeing(UUID calendarId) {
		return this.shares.ofResource(calendarId).stream().map(Share::householdId).toList();
	}

	/** Fails as if the calendar did not exist when the user cannot see it. */
	public void requireRead(UUID userId, UUID calendarId) {
		if (!levelFor(userId, calendarId).canRead()) {
			throw noSuchCalendar();
		}
	}

	public void requireWrite(UUID userId, UUID calendarId) {
		Level level = levelFor(userId, calendarId);
		if (!level.canRead()) {
			throw noSuchCalendar();
		}
		if (!level.canWrite()) {
			throw ApiException.forbidden("read-only", "You can view this calendar but not change it.");
		}
	}

	static ApiException noSuchCalendar() {
		return ApiException.notFound("no-such-calendar", "That calendar does not exist.");
	}

}
