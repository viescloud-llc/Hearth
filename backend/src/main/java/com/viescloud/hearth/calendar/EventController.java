package com.viescloud.hearth.calendar;

import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import com.viescloud.hearth.calendar.CalendarEditing.Scope;
import com.viescloud.hearth.identity.AuthenticatedUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/calendars/{calendarId}/events")
@Tag(name = "events")
class EventController {

	private final CalendarEditing editing;

	EventController(CalendarEditing editing) {
		this.editing = editing;
	}

	@Schema(name = "CreatedEvent", requiredProperties = "id")
	record Created(String id) {
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createEvent", summary = "Create an event in a calendar the user may change")
	Created create(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID calendarId,
			@Valid @RequestBody EventInput body) {
		return new Created(this.editing.create(user.id(), calendarId, body.content(), body.repeat()));
	}

	@PutMapping("/{eventId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "updateEvent",
			summary = "Change an event or one occurrence; with scope ALL, the whole repeating event")
	void update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID calendarId,
			@PathVariable String eventId, @RequestParam(defaultValue = "THIS") Scope scope,
			@Valid @RequestBody EventInput body) {
		this.editing.update(user.id(), calendarId, eventId, scope, body.etag(), body.content());
	}

	@DeleteMapping("/{eventId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "deleteEvent",
			summary = "Delete an event or one occurrence; with scope ALL, the whole repeating event")
	void delete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID calendarId,
			@PathVariable String eventId, @RequestParam(defaultValue = "THIS") Scope scope,
			@RequestParam(required = false) String etag) {
		this.editing.delete(user.id(), calendarId, eventId, scope, etag);
	}

}
