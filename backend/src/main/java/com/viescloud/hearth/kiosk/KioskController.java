package com.viescloud.hearth.kiosk;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import com.viescloud.hearth.calendar.CalendarEditing;
import com.viescloud.hearth.calendar.CalendarEditing.Editor;
import com.viescloud.hearth.calendar.CalendarEditing.Scope;
import com.viescloud.hearth.calendar.CalendarEvents;
import com.viescloud.hearth.calendar.EventInput;
import com.viescloud.hearth.calendar.Occurrence;
import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.household.Households.ProfileSummary;
import com.viescloud.hearth.identity.AttemptLimiter;
import com.viescloud.hearth.kiosk.KioskIdentity.Acting;
import com.viescloud.hearth.kiosk.KioskIdentity.ProfileChoice;
import com.viescloud.hearth.kiosk.Kiosks.Device;
import com.viescloud.hearth.kiosk.Kiosks.DeviceState;
import com.viescloud.hearth.kiosk.Kiosks.Pairing;
import com.viescloud.hearth.kiosk.Kiosks.Permission;
import com.viescloud.hearth.view.Views;
import com.viescloud.hearth.view.Views.Configuration;
import com.viescloud.hearth.view.Views.ViewCalendar;
import com.viescloud.hearth.web.ApiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * What a kiosk device uses. Nobody is signed in here: the caller is identified by the device token
 * in its cookie, obtained by pairing through a kiosk link.
 */
@RestController
@RequestMapping("/api/kiosk")
@Tag(name = "kiosk")
class KioskController {

	static final String COOKIE = "HEARTH_KIOSK";

	private final Kiosks kiosks;

	private final Views views;

	private final Households households;

	private final KioskStream stream;

	private final AttemptLimiter limiter;

	private final KioskIdentity identity;

	private final CalendarEvents events;

	private final CalendarEditing editing;

	KioskController(Kiosks kiosks, Views views, Households households, KioskStream stream, AttemptLimiter limiter,
			KioskIdentity identity, CalendarEvents events, CalendarEditing editing) {
		this.identity = identity;
		this.events = events;
		this.editing = editing;
		this.kiosks = kiosks;
		this.views = views;
		this.households = households;
		this.stream = stream;
		this.limiter = limiter;
	}

	@Schema(name = "KioskState", requiredProperties = { "state", "deviceName", "householdName", "permission" })
	record State(@Schema(description = "PENDING until an owner or maintainer approves the device") DeviceState state,
			String deviceName, String householdName, Permission permission,
			@Schema(description = "Who is identified on the screen right now, if anyone") Acting acting) {
	}

	record PairRequest(@NotBlank(message = "The link is not complete.") String token) {
	}

	@PostMapping("/pair")
	@Operation(operationId = "pairKiosk",
			summary = "Exchange a kiosk link for a device session, kept in a cookie so the link need not stay in the address bar")
	State pair(@Valid @RequestBody PairRequest body, HttpServletRequest request, HttpServletResponse response) {
		String limiterKey = "kiosk-pair:" + request.getRemoteAddr();
		this.limiter.check(limiterKey);
		Pairing pairing = this.kiosks.pair(body.token(), cookie(request)).orElse(null);
		if (pairing == null) {
			this.limiter.recordFailure(limiterKey);
			throw ApiException.notFound("no-such-link", "This kiosk link is not valid, or it has been revoked.");
		}
		ResponseCookie cookie = ResponseCookie.from(COOKIE, pairing.deviceToken())
			.httpOnly(true)
			.secure(request.isSecure())
			.sameSite("Lax")
			.path("/api/kiosk")
			.maxAge(Duration.ofDays(400))
			.build();
		response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
		return state(pairing.device());
	}

	@GetMapping("/state")
	@Operation(operationId = "getKioskState", summary = "Whether this device is paired, and with which household")
	State state(HttpServletRequest request) {
		return state(device(request));
	}

	@GetMapping("/view")
	@Operation(operationId = "getKioskView",
			summary = "The family view this device shows, plus the identified person's own calendars while unlocked")
	Configuration view(HttpServletRequest request) {
		return view(approved(request));
	}

	@GetMapping("/events")
	@Operation(operationId = "listKioskEvents",
			summary = "What the device shows between two moments; changeable only where both the link and the share allow")
	List<Occurrence> events(HttpServletRequest request, @RequestParam Instant from, @RequestParam Instant to) {
		Device device = approved(request);
		List<UUID> shown = view(device).calendars()
			.stream()
			.filter(ViewCalendar::shown)
			.map(entry -> entry.calendar().id())
			.toList();
		return this.events.occurrences(calendarId -> this.identity.level(device, calendarId), shown, from, to);
	}

	private Configuration view(Device device) {
		Configuration family = this.views.family(device.householdId());
		UUID unlocked = this.identity.unlockedUser(device).orElse(null);
		if (unlocked == null) {
			return family;
		}
		// While unlocked: the person's own calendars, as they chose them for their personal view.
		List<ViewCalendar> calendars = new ArrayList<>(family.calendars());
		for (ViewCalendar own : this.views.personal(unlocked).calendars()) {
			boolean present = calendars.stream().anyMatch(entry -> entry.calendar().id().equals(own.calendar().id()));
			if (own.calendar().own() && own.shown() && !present) {
				calendars.add(own);
			}
		}
		return new Configuration(family.id(), family.layout(), family.theme(), family.colourBy(), calendars,
				family.defaultCalendarId());
	}

	// ---- Who are you?

	@GetMapping("/profiles")
	@Operation(operationId = "listKioskProfiles", summary = "The household's profiles, to pick who is at the screen")
	List<ProfileChoice> profiles(HttpServletRequest request) {
		return this.identity.choices(approved(request));
	}

	record Identify(@NotNull(message = "Choose who you are.") UUID profileId,
			@Schema(description = "Required when the profile has a PIN") String pin,
			@Schema(description = "Also show this person's own calendars; needs their opt-in and their PIN") Boolean unlock) {
	}

	@PostMapping("/acting")
	@Operation(operationId = "identifyOnKiosk",
			summary = "Say who is at the screen, so changes are attributed; with unlock, also show their own calendars")
	Acting identify(HttpServletRequest request, @Valid @RequestBody Identify body) {
		return this.identity.identify(approved(request), body.profileId(), body.pin(),
				Boolean.TRUE.equals(body.unlock()));
	}

	@PostMapping("/acting/activity")
	@Operation(operationId = "reportKioskActivity",
			summary = "Someone is using the screen: keep the identification for another full period")
	State activity(HttpServletRequest request) {
		Device device = approved(request);
		Acting acting = this.identity.activity(device).orElse(null);
		return new State(device.state(), device.name(), this.households.nameOf(device.householdId()).orElse(""),
				device.permission(), acting);
	}

	@PostMapping("/acting/lock")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "lockKiosk", summary = "Put the identified person's own calendars away, keeping them identified")
	void lock(HttpServletRequest request) {
		this.identity.lock(approved(request));
	}

	@DeleteMapping("/acting")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "signOutOfKiosk", summary = "Nobody is at the screen any more")
	void signOut(HttpServletRequest request) {
		this.identity.signOut(approved(request));
	}

	// ---- Changing events: always as the identified profile

	@PostMapping("/calendars/{calendarId}/events")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "createKioskEvent", summary = "Create an event as the person identified on the screen")
	CreatedEvent createEvent(HttpServletRequest request, @PathVariable UUID calendarId,
			@Valid @RequestBody EventInput body) {
		Device device = approved(request);
		Editor editor = editor(device);
		String id = this.editing.create(editor, this.identity.level(device, calendarId), calendarId, body.content(),
				body.repeat());
		this.identity.activity(device);
		return new CreatedEvent(id);
	}

	@Schema(name = "CreatedKioskEvent", requiredProperties = "id")
	record CreatedEvent(String id) {
	}

	@PutMapping("/calendars/{calendarId}/events/{eventId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "updateKioskEvent", summary = "Change an event as the person identified on the screen")
	void updateEvent(HttpServletRequest request, @PathVariable UUID calendarId, @PathVariable String eventId,
			@RequestParam(defaultValue = "THIS") Scope scope, @Valid @RequestBody EventInput body) {
		Device device = approved(request);
		Editor editor = editor(device);
		this.editing.update(editor, this.identity.level(device, calendarId), calendarId, eventId, scope, body.etag(),
				body.content());
		this.identity.activity(device);
	}

	@DeleteMapping("/calendars/{calendarId}/events/{eventId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "deleteKioskEvent", summary = "Delete an event as the person identified on the screen")
	void deleteEvent(HttpServletRequest request, @PathVariable UUID calendarId, @PathVariable String eventId,
			@RequestParam(defaultValue = "THIS") Scope scope, @RequestParam(required = false) String etag) {
		Device device = approved(request);
		Editor editor = editor(device);
		this.editing.delete(editor, this.identity.level(device, calendarId), calendarId, eventId, scope, etag);
		this.identity.activity(device);
	}

	/** There are no anonymous changes: someone has to have said who they are, and not too long ago. */
	private Editor editor(Device device) {
		if (device.actingProfileId() == null) {
			throw new ApiException(HttpStatus.FORBIDDEN, "who-are-you", "Say who you are before changing the calendar.");
		}
		UUID userId = this.households.profile(device.actingProfileId()).map(ProfileSummary::userId).orElse(null);
		return new Editor(userId, device.actingProfileId(), device.id(), device.householdId());
	}

	/** A long-lived connection on which the device is told when to reload. */
	@Hidden
	@GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	SseEmitter stream(HttpServletRequest request) {
		// A device still waiting for approval listens too, so it starts by itself once approved.
		Device device = device(request);
		return this.stream.open(device.id(), device.householdId());
	}

	private State state(Device device) {
		return new State(device.state(), device.name(), this.households.nameOf(device.householdId()).orElse(""),
				device.permission(), this.identity.acting(device).orElse(null));
	}

	private Device approved(HttpServletRequest request) {
		Device device = device(request);
		if (device.state() != DeviceState.APPROVED) {
			throw ApiException.forbidden("device-pending",
					"This screen is waiting for the household's owner or a maintainer to approve it.");
		}
		return device;
	}

	private Device device(HttpServletRequest request) {
		Device device = this.kiosks.device(cookie(request))
			.orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "not-paired",
					"This screen is not paired with a household."));
		this.kiosks.seen(device.id());
		return device;
	}

	private static String cookie(HttpServletRequest request) {
		if (request.getCookies() != null) {
			for (Cookie cookie : request.getCookies()) {
				if (cookie.getName().equals(COOKIE)) {
					return cookie.getValue();
				}
			}
		}
		return null;
	}

}
