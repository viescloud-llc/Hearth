package com.viescloud.hearth.calendar;

import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import com.viescloud.hearth.calendar.CalendarProvider.Access;
import com.viescloud.hearth.calendar.CalendarStore.StoredCalendar;
import com.viescloud.hearth.connection.Connection;
import com.viescloud.hearth.connection.Connections;
import com.viescloud.hearth.connection.Share;
import com.viescloud.hearth.connection.SharePermission;
import com.viescloud.hearth.connection.Shares;
import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.identity.AuthenticatedUser;
import com.viescloud.hearth.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "sharing")
class SharingController {

	private final CalendarStore store;

	private final Connections connections;

	private final Shares shares;

	private final Households households;

	SharingController(CalendarStore store, Connections connections, Shares shares, Households households) {
		this.store = store;
		this.connections = connections;
		this.shares = shares;
		this.households = households;
	}

	@Schema(name = "CalendarShare", requiredProperties = { "householdId", "permission" })
	record ShareView(UUID householdId, SharePermission permission,
			@Schema(description = "The household member this calendar is about, if tagged") UUID taggedProfileId) {

		static ShareView of(Share share) {
			return new ShareView(share.householdId(), share.permission(), share.taggedProfileId());
		}

	}

	record ShareRequest(@NotNull(message = "Choose view or change.") SharePermission permission,
			@Schema(description = "A profile of that household; absent for no tag") UUID taggedProfileId) {
	}

	@PutMapping("/calendars/{calendarId}/shares/{householdId}")
	@Operation(operationId = "shareCalendar",
			summary = "Share a calendar with a household, or change how it is shared (whoever manages the connection)")
	ShareView share(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID calendarId,
			@PathVariable UUID householdId, @Valid @RequestBody ShareRequest body) {
		StoredCalendar calendar = managedCalendar(calendarId, user.id());
		if (body.permission() == SharePermission.WRITE && calendar.access() == Access.READER) {
			throw ApiException.conflict("read-only-at-provider",
					"The connected account can only view this calendar, so it cannot be shared for changing.");
		}
		return ShareView.of(this.shares.put(calendar.connectionId(), calendarId, user.id(), householdId,
				body.permission(), body.taggedProfileId()));
	}

	@DeleteMapping("/calendars/{calendarId}/shares/{householdId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "unshareCalendar",
			summary = "Stop sharing a calendar with a household (whoever manages the connection)")
	void unshare(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID calendarId,
			@PathVariable UUID householdId) {
		StoredCalendar calendar = managedCalendar(calendarId, user.id());
		this.shares.remove(calendar.connectionId(), calendarId, user.id(), householdId);
	}

	@Schema(name = "HouseholdCalendar", requiredProperties = { "id", "name", "permission", "householdOwned" })
	record HouseholdCalendarView(UUID id, String name, String colour, String timeZone,
			@Schema(description = "What the household may do: never more than the connected account may") SharePermission permission,
			UUID taggedProfileId,
			@Schema(description = "The profile of the member who shares it; absent when the household owns the connection or the member has left") UUID sharedByProfileId,
			boolean householdOwned) {
	}

	@GetMapping("/households/{householdId}/calendars")
	@Operation(operationId = "listHouseholdCalendars", summary = "The calendars shared with a household, for its members")
	List<HouseholdCalendarView> householdCalendars(@AuthenticationPrincipal AuthenticatedUser user,
			@PathVariable UUID householdId) {
		this.households.requireMember(householdId, user.id());
		return this.shares.withHousehold(householdId).stream().flatMap(share -> {
			StoredCalendar calendar = this.store.find(share.resourceId()).orElse(null);
			Connection connection = this.connections.find(share.connectionId()).orElse(null);
			if (calendar == null || connection == null) {
				return java.util.stream.Stream.empty();
			}
			SharePermission effective = (calendar.access() == Access.READER) ? SharePermission.READ
					: share.permission();
			UUID sharedBy = connection.householdOwned() ? null
					: this.households.membership(householdId, connection.ownerUserId())
						.map(Households.Membership::profileId)
						.orElse(null);
			return java.util.stream.Stream.of(new HouseholdCalendarView(calendar.id(), calendar.name(),
					calendar.colour(), calendar.timeZone(), effective, share.taggedProfileId(), sharedBy,
					connection.householdOwned()));
		}).toList();
	}

	/** The calendar, if the user manages the connection it comes from; otherwise as if it did not exist. */
	private StoredCalendar managedCalendar(UUID calendarId, UUID userId) {
		StoredCalendar calendar = this.store.find(calendarId).orElseThrow(CalendarAccess::noSuchCalendar);
		boolean managed = this.connections.find(calendar.connectionId())
			.map(connection -> this.connections.canManage(connection, userId))
			.orElse(false);
		if (!managed) {
			throw CalendarAccess.noSuchCalendar();
		}
		return calendar;
	}

}
