package com.viescloud.hearth.calendar;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import com.viescloud.hearth.calendar.CalendarEditing.EventEdited;
import com.viescloud.hearth.calendar.CalendarStore.StoredCalendar;
import com.viescloud.hearth.connection.Connection;
import com.viescloud.hearth.connection.Connections;
import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.identity.UserAccount;
import com.viescloud.hearth.identity.Users;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Records every change made through Hearth by someone other than the calendar's own manager, and
 * every change made on a kiosk. The provider attributes all of them to the connection's owner;
 * this is where the owner finds out who it really was.
 */
@Service
public class AuditLog {

	private static final int LISTED = 100;

	@Schema(name = "AuditEntry", requiredProperties = { "id", "at", "action", "calendarName", "actorName", "onKiosk" })
	public record Entry(UUID id, Instant at,
			@Schema(description = "CREATED, UPDATED, UPDATED_ALL, DELETED or DELETED_ALL") String action,
			String calendarName, String summary, @Schema(description = "Who made the change, as named at the time") String actorName,
			@Schema(description = "Whether it was made on a kiosk screen") boolean onKiosk) {
	}

	private final JdbcTemplate jdbc;

	private final CalendarStore store;

	private final Connections connections;

	private final Households households;

	private final Users users;

	AuditLog(JdbcTemplate jdbc, CalendarStore store, Connections connections, Households households, Users users) {
		this.jdbc = jdbc;
		this.store = store;
		this.connections = connections;
		this.households = households;
		this.users = users;
	}

	@EventListener
	void onEventEdited(EventEdited edit) {
		StoredCalendar calendar = this.store.find(edit.calendarId()).orElse(null);
		if (calendar == null) {
			return;
		}
		Connection connection = this.connections.find(calendar.connectionId()).orElse(null);
		boolean ownChange = edit.deviceId() == null && connection != null && edit.userId() != null
				&& this.connections.canManage(connection, edit.userId());
		if (ownChange) {
			// Someone changing a calendar they manage, signed in as themselves: nothing to attribute.
			return;
		}
		String actor = null;
		if (edit.profileId() != null) {
			actor = this.households.profile(edit.profileId()).map(Households.ProfileSummary::displayName).orElse(null);
		}
		if (actor == null && edit.userId() != null) {
			actor = this.users.find(edit.userId()).map(UserAccount::displayName).orElse(null);
		}
		this.jdbc.update("""
				insert into audit_entry (id, action, calendar_id, connection_id, calendar_name, provider_event_id,
				    summary, user_id, profile_id, actor_name, device_id, household_id, through_share)
				values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				""", UUID.randomUUID(), edit.action(), calendar.id(), calendar.connectionId(), calendar.name(),
				edit.providerEventId(), edit.summary(), edit.userId(), edit.profileId(),
				(actor != null) ? actor : "Someone", edit.deviceId(), edit.householdId(), true);
	}

	/**
	 * The most recent entries the user may see: changes to calendars of connections they manage, and
	 * changes made on the kiosks of households they manage.
	 */
	public List<Entry> visibleTo(UUID userId) {
		List<UUID> connectionIds = new ArrayList<>();
		this.connections.ownedBy(userId).forEach(connection -> connectionIds.add(connection.id()));
		List<UUID> householdIds = new ArrayList<>();
		for (Households.Membership membership : this.households.membershipsOf(userId)) {
			if (membership.role().canManage()) {
				householdIds.add(membership.householdId());
				// Connections owned by households the user manages are theirs to oversee too.
				this.connections.ownedByHousehold(membership.householdId())
					.forEach(connection -> connectionIds.add(connection.id()));
			}
		}
		if (connectionIds.isEmpty() && householdIds.isEmpty()) {
			return List.of();
		}
		return this.jdbc.query("""
				select id, at, action, calendar_name, summary, actor_name, device_id from audit_entry
				where connection_id = any(?) or household_id = any(?)
				order by at desc, id limit ?
				""",
				(row, index) -> new Entry(row.getObject("id", UUID.class), row.getTimestamp("at").toInstant(),
						row.getString("action"), row.getString("calendar_name"), row.getString("summary"),
						row.getString("actor_name"), row.getObject("device_id") != null),
				connectionIds.toArray(UUID[]::new), householdIds.toArray(UUID[]::new), LISTED);
	}

}
