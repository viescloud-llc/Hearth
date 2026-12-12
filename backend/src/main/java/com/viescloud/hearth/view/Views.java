package com.viescloud.hearth.view;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import com.viescloud.hearth.calendar.CalendarAccess;
import com.viescloud.hearth.calendar.CalendarAccess.AvailableCalendar;
import com.viescloud.hearth.calendar.CalendarAccess.Level;
import com.viescloud.hearth.calendar.CalendarEvents;
import com.viescloud.hearth.calendar.Occurrence;
import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.web.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Views are stored configuration, not code: a layout template, a theme, a colouring rule and the
 * calendars to show. The personal view and the family view are the same thing with different owners.
 */
@Service
public class Views {

	/** The layout templates and themes this version ships. More can be added without touching the widgets. */
	public static final Set<String> LAYOUTS = Set.of("standard");

	public static final Set<String> THEMES = Set.of("hearth");

	public enum ColourBy {

		CALENDAR, PERSON

	}

	@Schema(name = "ViewCalendar", requiredProperties = { "calendar", "shown" })
	public record ViewCalendar(AvailableCalendar calendar, boolean shown) {
	}

	@Schema(name = "ViewConfiguration", requiredProperties = { "id", "layout", "theme", "colourBy", "calendars" })
	public record Configuration(UUID id, String layout, String theme, ColourBy colourBy,
			@Schema(description = "Every calendar the view could show, each marked shown or not") List<ViewCalendar> calendars,
			@Schema(description = "The calendar preselected for new events, if one is set and can still be changed") UUID defaultCalendarId) {
	}

	/** What may change in a view; anything absent stays as it is. */
	@Schema(name = "ViewUpdate")
	public record Update(@Schema(description = "Absent keeps the current layout") String layout,
			@Schema(description = "Absent keeps the current theme") String theme,
			@Schema(description = "Absent keeps the current rule") ColourBy colourBy,
			@Schema(description = "Calendar ID to whether it is shown; calendars not mentioned keep their state") Map<UUID, Boolean> shown,
			@Schema(description = "The calendar preselected for new events; must be one the view can change") UUID defaultCalendarId,
			@Schema(description = "True removes the preselection") Boolean clearDefaultCalendar) {
	}

	/** Published when a household's family view was reconfigured. */
	public record FamilyViewChanged(UUID householdId) {
	}

	private final JdbcTemplate jdbc;

	private final CalendarAccess access;

	private final CalendarEvents events;

	private final Households households;

	private final ApplicationEventPublisher publisher;

	Views(JdbcTemplate jdbc, CalendarAccess access, CalendarEvents events, Households households,
			ApplicationEventPublisher publisher) {
		this.jdbc = jdbc;
		this.access = access;
		this.events = events;
		this.households = households;
		this.publisher = publisher;
	}

	/** The user's personal view, created with defaults the first time it is asked for. */
	@Transactional
	public Configuration personal(UUID userId) {
		UUID viewId = viewOf("owner_user_id", userId);
		return configuration(viewId, this.access.availableTo(userId), false);
	}

	@Transactional
	public Configuration updatePersonal(UUID userId, Update update) {
		UUID viewId = viewOf("owner_user_id", userId);
		List<AvailableCalendar> available = this.access.availableTo(userId);
		apply(viewId, update, available);
		return configuration(viewId, available, false);
	}

	/** What the personal view shows in {@code [from, to)}: only calendars the user can still read. */
	@Transactional
	public List<Occurrence> personalEvents(UUID userId, Instant from, Instant to) {
		return this.events.occurrences(userId, shown(personal(userId)), from, to);
	}

	/**
	 * A household's family view: everything shared with the household, unless its owner or a
	 * maintainer chose to leave a calendar out. Callers decide who may see it.
	 */
	@Transactional
	public Configuration family(UUID householdId) {
		UUID viewId = viewOf("owner_household_id", householdId);
		return configuration(viewId, this.access.sharedWith(householdId), true);
	}

	/** Reconfigures the family view; only the household's owner and maintainers may. */
	@Transactional
	public Configuration updateFamily(UUID householdId, UUID userId, Update update) {
		this.households.requireManager(householdId, userId);
		UUID viewId = viewOf("owner_household_id", householdId);
		List<AvailableCalendar> available = this.access.sharedWith(householdId);
		apply(viewId, update, available);
		this.publisher.publishEvent(new FamilyViewChanged(householdId));
		return configuration(viewId, available, true);
	}

	/**
	 * What the family view shows in {@code [from, to)}.
	 * @param ceiling the most the viewer may do, whatever the shares allow: a read-only kiosk passes READ
	 */
	@Transactional
	public List<Occurrence> familyEvents(UUID householdId, Level ceiling, Instant from, Instant to) {
		return this.events.occurrencesForHousehold(householdId, ceiling, shown(family(householdId)), from, to);
	}

	private static List<UUID> shown(Configuration view) {
		return view.calendars().stream().filter(ViewCalendar::shown).map(calendar -> calendar.calendar().id()).toList();
	}

	private UUID viewOf(String ownerColumn, UUID ownerId) {
		List<UUID> existing = this.jdbc.queryForList("select id from view where " + ownerColumn + " = ?", UUID.class,
				ownerId);
		if (!existing.isEmpty()) {
			return existing.get(0);
		}
		UUID id = UUID.randomUUID();
		this.jdbc.update("insert into view (id, " + ownerColumn
				+ ", layout, theme, colour_by) values (?, ?, 'standard', 'hearth', 'CALENDAR') on conflict do nothing",
				id, ownerId);
		return this.jdbc.queryForObject("select id from view where " + ownerColumn + " = ?", UUID.class, ownerId);
	}

	private void apply(UUID viewId, Update update, List<AvailableCalendar> available) {
		if (update.layout() != null && !LAYOUTS.contains(update.layout())) {
			throw ApiException.badRequest("no-such-layout", "That layout does not exist.");
		}
		if (update.theme() != null && !THEMES.contains(update.theme())) {
			throw ApiException.badRequest("no-such-theme", "That theme does not exist.");
		}
		this.jdbc.update(
				"update view set layout = coalesce(?, layout), theme = coalesce(?, theme), colour_by = coalesce(?, colour_by) where id = ?",
				update.layout(), update.theme(), (update.colourBy() != null) ? update.colourBy().name() : null, viewId);
		if (Boolean.TRUE.equals(update.clearDefaultCalendar())) {
			this.jdbc.update("update view set default_calendar_id = null where id = ?", viewId);
		}
		else if (update.defaultCalendarId() != null) {
			boolean writable = available.stream()
				.anyMatch(calendar -> calendar.id().equals(update.defaultCalendarId()) && calendar.level().canWrite());
			if (!writable) {
				throw ApiException.badRequest("not-writable",
						"New events can only default to a calendar this view may change.");
			}
			this.jdbc.update("update view set default_calendar_id = ? where id = ?", update.defaultCalendarId(), viewId);
		}
		if (update.shown() == null) {
			return;
		}
		Set<UUID> allowed = available.stream().map(AvailableCalendar::id).collect(java.util.stream.Collectors.toSet());
		update.shown().forEach((calendarId, show) -> {
			// A choice about a calendar the owner cannot see is ignored rather than stored.
			if (allowed.contains(calendarId) && show != null) {
				this.jdbc.update("""
						insert into view_calendar (view_id, calendar_id, shown) values (?, ?, ?)
						on conflict (view_id, calendar_id) do update set shown = excluded.shown
						""", viewId, calendarId, show);
			}
		});
	}

	/**
	 * @param sharedShownByDefault whether calendars that are not the owner's own appear unless
	 * switched off (a family view) or only once switched on (a personal view)
	 */
	private Configuration configuration(UUID viewId, List<AvailableCalendar> available, boolean sharedShownByDefault) {
		Map<UUID, Boolean> choices = new HashMap<>();
		this.jdbc.query("select calendar_id, shown from view_calendar where view_id = ?",
				row -> {
					choices.put(row.getObject("calendar_id", UUID.class), row.getBoolean("shown"));
				}, viewId);
		List<ViewCalendar> calendars = available.stream()
			.map(calendar -> new ViewCalendar(calendar,
					choices.getOrDefault(calendar.id(), calendar.own() || sharedShownByDefault)))
			.toList();
		return this.jdbc.queryForObject("select layout, theme, colour_by, default_calendar_id from view where id = ?",
				(row, index) -> {
					UUID preferred = row.getObject("default_calendar_id", UUID.class);
					// Offered only while it is still shown and may still be changed.
					boolean usable = calendars.stream()
						.anyMatch(entry -> entry.shown() && entry.calendar().id().equals(preferred)
								&& entry.calendar().level().canWrite());
					return new Configuration(viewId, row.getString("layout"), row.getString("theme"),
							ColourBy.valueOf(row.getString("colour_by")), calendars, usable ? preferred : null);
				}, viewId);
	}

}
