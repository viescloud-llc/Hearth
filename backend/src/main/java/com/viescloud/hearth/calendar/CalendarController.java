package com.viescloud.hearth.calendar;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.viescloud.hearth.calendar.CalendarProvider.Access;
import com.viescloud.hearth.connection.Connection;
import com.viescloud.hearth.connection.Connections;
import com.viescloud.hearth.connection.Shares;
import com.viescloud.hearth.identity.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/connections/{connectionId}")
@Tag(name = "calendars")
class CalendarController {

	private final Connections connections;

	private final CalendarStore store;

	private final CalendarSync sync;

	private final Shares shares;

	CalendarController(Connections connections, CalendarStore store, CalendarSync sync, Shares shares) {
		this.shares = shares;
		this.connections = connections;
		this.store = store;
		this.sync = sync;
	}

	@Schema(name = "ConnectionCalendar", requiredProperties = { "id", "name", "access", "primary", "eventCount", "shares",
			"shareableWith" })
	record CalendarView(UUID id, String name, String colour, String timeZone,
			@Schema(description = "What the connected account may do with this calendar at the provider") Access access,
			boolean primary, @Schema(description = "Absent until the first copy has finished") Instant lastSyncedAt,
			int eventCount,
			@Schema(description = "The households this calendar is shared with") List<SharingController.ShareView> shares,
			@Schema(description = "The households the caller may share this calendar with") List<UUID> shareableWith) {
	}

	@GetMapping("/calendars")
	@Operation(operationId = "listConnectionCalendars", summary = "The calendars of a connection the user manages")
	List<CalendarView> calendars(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID connectionId) {
		Connection connection = this.connections.requireManaged(connectionId, user.id());
		List<UUID> shareableWith = this.shares.eligibleHouseholds(connection, user.id());
		return this.store.calendarsOf(connectionId)
			.stream()
			.map(calendar -> new CalendarView(calendar.id(), calendar.name(), calendar.colour(), calendar.timeZone(),
					calendar.access(), calendar.primary(), calendar.lastSyncedAt(), calendar.eventCount(),
					this.shares.ofResource(calendar.id()).stream().map(SharingController.ShareView::of).toList(),
					shareableWith))
			.toList();
	}

	@PostMapping("/refresh")
	@Operation(operationId = "refreshConnection",
			summary = "Bring a connection's calendars and events up to date now, and return its calendars")
	List<CalendarView> refresh(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID connectionId) {
		this.connections.requireManaged(connectionId, user.id());
		this.sync.refresh(connectionId);
		return calendars(user, connectionId);
	}

}
