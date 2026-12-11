package com.viescloud.hearth.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import com.viescloud.hearth.connection.Connections;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

/** Google Calendar, read through its REST interface. */
@Component
class GoogleCalendarProvider implements CalendarProvider {

	private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
	};

	private final RestClient http = RestClient.create();

	private final ObjectMapper json;

	private final String api;

	GoogleCalendarProvider(ObjectMapper json, @Value("${hearth.google.calendar-api-uri}") String api) {
		this.json = json;
		this.api = api;
	}

	@Override
	public String id() {
		return Connections.GOOGLE;
	}

	@Override
	public List<ProviderCalendar> listCalendars(String accessToken) {
		List<ProviderCalendar> calendars = new java.util.ArrayList<>();
		String pageToken = null;
		do {
			UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(this.api + "/users/me/calendarList")
				.queryParam("maxResults", 250);
			if (pageToken != null) {
				uri.queryParam("pageToken", pageToken);
			}
			Map<String, Object> page = get(uri, accessToken);
			for (Map<String, Object> item : items(page)) {
				if (Boolean.TRUE.equals(item.get("deleted"))) {
					continue;
				}
				String name = text(item, "summaryOverride");
				calendars.add(new ProviderCalendar(text(item, "id"), (name != null) ? name : text(item, "summary"),
						text(item, "backgroundColor"), text(item, "timeZone"), access(text(item, "accessRole")),
						Boolean.TRUE.equals(item.get("primary"))));
			}
			pageToken = text(page, "nextPageToken");
		}
		while (pageToken != null);
		return calendars;
	}

	@Override
	public EventPage listEvents(String accessToken, String providerCalendarId, String syncToken, String pageToken) {
		// Repeating events are kept as Google holds them (one event with rules, plus its exceptions),
		// not expanded into occurrences.
		UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(this.api + "/calendars/{calendarId}/events")
			.queryParam("maxResults", 2500)
			.queryParam("singleEvents", false);
		if (syncToken != null) {
			uri.queryParam("syncToken", syncToken);
		}
		if (pageToken != null) {
			uri.queryParam("pageToken", pageToken);
		}
		Map<String, Object> page;
		try {
			page = get(uri.uriVariables(Map.of("calendarId", providerCalendarId)), accessToken);
		}
		catch (HttpClientErrorException ex) {
			if (ex.getStatusCode() == HttpStatus.GONE) {
				throw new SyncPositionLostException();
			}
			if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
				throw new CalendarGoneException();
			}
			throw ex;
		}
		List<ProviderEvent> events = items(page).stream().map(this::event).toList();
		return new EventPage(events, text(page, "nextPageToken"), text(page, "nextSyncToken"));
	}

	private ProviderEvent event(Map<String, Object> item) {
		Object recurrence = item.get("recurrence");
		String rules = (recurrence instanceof List<?> lines && !lines.isEmpty())
				? String.join("\n", lines.stream().map(String::valueOf).toList()) : null;
		String updated = text(item, "updated");
		return new ProviderEvent(text(item, "id"), text(item, "etag"), text(item, "iCalUID"),
				status(text(item, "status")), text(item, "summary"), text(item, "description"),
				text(item, "location"), time(item.get("start")), time(item.get("end")), rules,
				text(item, "recurringEventId"), time(item.get("originalStartTime")), text(item, "htmlLink"),
				(updated != null) ? OffsetDateTime.parse(updated).toInstant() : null,
				this.json.writeValueAsString(item));
	}

	/** Google gives {@code date} for all-day events and {@code dateTime} with an offset otherwise. */
	private static EventTime time(Object value) {
		if (!(value instanceof Map<?, ?> time)) {
			return null;
		}
		Object date = time.get("date");
		Object dateTime = time.get("dateTime");
		Object zone = time.get("timeZone");
		if (date != null) {
			return new EventTime(LocalDate.parse(date.toString()), null, null);
		}
		if (dateTime != null) {
			Instant instant = OffsetDateTime.parse(dateTime.toString()).toInstant();
			return new EventTime(null, instant, (zone != null) ? zone.toString() : null);
		}
		return null;
	}

	private static Access access(String role) {
		if (role == null) {
			return null;
		}
		return switch (role) {
			case "owner" -> Access.OWNER;
			case "writer" -> Access.WRITER;
			case "reader" -> Access.READER;
			default -> null;
		};
	}

	private static Status status(String status) {
		if ("cancelled".equals(status)) {
			return Status.CANCELLED;
		}
		return "tentative".equals(status) ? Status.TENTATIVE : Status.CONFIRMED;
	}

	private Map<String, Object> get(UriComponentsBuilder uri, String accessToken) {
		try {
			return this.http.get()
				.uri(uri.encode().build().toUri())
				.headers(headers -> headers.setBearerAuth(accessToken))
				.retrieve()
				.body(JSON);
		}
		catch (HttpClientErrorException.Unauthorized ex) {
			throw new AccessRejectedException();
		}
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> items(Map<String, Object> page) {
		Object items = page.get("items");
		return (items instanceof List<?> list) ? (List<Map<String, Object>>) list : List.of();
	}

	private static String text(Map<String, Object> map, String key) {
		Object value = map.get(key);
		return (value != null) ? value.toString() : null;
	}

}
