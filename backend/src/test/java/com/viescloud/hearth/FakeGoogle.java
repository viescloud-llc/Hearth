package com.viescloud.hearth;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.ObjectMapper;

/**
 * Stands in for Google in tests: the token, account and revocation endpoints and the parts of the
 * Calendar API Hearth uses, including paging, sync tokens and their expiry.
 *
 * An authorisation code is {@code code:<email>}; consent itself (the browser visit to Google) is
 * skipped by tests, which call Hearth's callback directly.
 */
public final class FakeGoogle {

	public static final FakeGoogle INSTANCE = new FakeGoogle();

	private static final ObjectMapper JSON = new ObjectMapper();

	private static final int PAGE_SIZE = 2;

	private final HttpServer server;

	/** Refresh tokens Google still honours. */
	private final Set<String> grants = ConcurrentHashMap.newKeySet();

	private final Map<String, List<Map<String, Object>>> calendars = new ConcurrentHashMap<>();

	/** Per calendar ID: event ID to the event and the version at which it last changed. */
	private final Map<String, Map<String, Versioned>> events = new ConcurrentHashMap<>();

	private int version;

	private int accessTokens;

	public final List<String> revoked = new CopyOnWriteArrayList<>();

	/** The form parameters of every token request, in order. */
	public final List<Map<String, String>> tokenRequests = new CopyOnWriteArrayList<>();

	/** The sync token sent with each first-page event listing, or "" for a listing from scratch. */
	public final List<String> eventListings = new CopyOnWriteArrayList<>();

	public volatile boolean forgetSyncTokens;

	/** Every change Hearth asked for, as "METHOD calendar[/event]". */
	public final List<String> writes = new CopyOnWriteArrayList<>();

	private int created;

	private record Versioned(Map<String, Object> event, int version) {
	}

	private FakeGoogle() {
		try {
			this.server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
		this.server.createContext("/auth", this::consent);
		this.server.createContext("/token", this::token);
		this.server.createContext("/userinfo", this::userinfo);
		this.server.createContext("/revoke", this::revoke);
		this.server.createContext("/calendar/v3/users/me/calendarList", this::calendarList);
		this.server.createContext("/calendar/v3/calendars/", this::events);
		this.server.start();
	}

	public String url(String path) {
		return "http://localhost:" + this.server.getAddress().getPort() + path;
	}

	public synchronized void reset() {
		this.grants.clear();
		this.calendars.clear();
		this.events.clear();
		this.revoked.clear();
		this.tokenRequests.clear();
		this.eventListings.clear();
		this.writes.clear();
		this.forgetSyncTokens = false;
	}

	// ---- What tests arrange

	public synchronized void calendar(String email, String id, String name, String accessRole, boolean primary) {
		Map<String, Object> calendar = new LinkedHashMap<>();
		calendar.put("id", id);
		calendar.put("summary", name);
		// Google gives every calendar a colour; vary it so calendars can be told apart.
		String[] palette = { "#16a765", "#4285f4", "#f6bf26", "#d50000", "#8e24aa" };
		calendar.put("backgroundColor", palette[this.calendars.values().stream().mapToInt(List::size).sum() % palette.length]);
		calendar.put("timeZone", "Europe/Paris");
		calendar.put("accessRole", accessRole);
		if (primary) {
			calendar.put("primary", true);
		}
		this.calendars.computeIfAbsent(email, key -> new ArrayList<>()).add(calendar);
		this.events.computeIfAbsent(id, key -> new LinkedHashMap<>());
	}

	public synchronized void removeCalendar(String email, String id) {
		this.calendars.get(email).removeIf(calendar -> calendar.get("id").equals(id));
		this.events.remove(id);
	}

	/** Adds or replaces an event, as Google's JSON. */
	public synchronized void event(String calendarId, Map<String, Object> event) {
		Map<String, Object> copy = new LinkedHashMap<>(event);
		copy.putIfAbsent("status", "confirmed");
		copy.put("etag", "\"etag-" + (this.version + 1) + "\"");
		copy.put("updated", "2026-12-01T10:00:00.000Z");
		this.events.get(calendarId).put((String) copy.get("id"), new Versioned(copy, ++this.version));
	}

	/** The event as Google currently holds it, or null. */
	public synchronized Map<String, Object> stored(String calendarId, String eventId) {
		Versioned versioned = this.events.get(calendarId).get(eventId);
		return (versioned != null) ? versioned.event() : null;
	}

	/** Deletes an event the way Google reports it: as a cancelled stub. */
	public synchronized void cancel(String calendarId, String eventId) {
		Map<String, Object> stub = new LinkedHashMap<>();
		stub.put("id", eventId);
		stub.put("status", "cancelled");
		this.events.get(calendarId).put(eventId, new Versioned(stub, ++this.version));
	}

	/** The person removes Hearth's access in their Google account. */
	public synchronized void withdrawAccess(String email) {
		this.grants.remove("refresh:" + email);
	}

	// ---- Endpoints

	/** The account that "approves" when a browser is sent to the consent page. */
	public volatile String consentAs = "demo@example.org";

	/** Google's consent page, with the person's approval taken as given: straight back to Hearth with a code. */
	private void consent(HttpExchange exchange) throws IOException {
		Map<String, String> query = form(exchange.getRequestURI().getRawQuery());
		String back = query.get("redirect_uri") + "?code="
				+ java.net.URLEncoder.encode("code:" + this.consentAs, StandardCharsets.UTF_8) + "&state="
				+ java.net.URLEncoder.encode(query.get("state"), StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Location", back);
		exchange.sendResponseHeaders(302, -1);
		exchange.close();
	}

	private synchronized void token(HttpExchange exchange) throws IOException {
		Map<String, String> form = form(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
		this.tokenRequests.add(form);
		String email;
		Map<String, Object> body = new LinkedHashMap<>();
		if ("authorization_code".equals(form.get("grant_type")) && form.get("code").startsWith("code:")) {
			email = form.get("code").substring("code:".length());
			this.grants.add("refresh:" + email);
			body.put("refresh_token", "refresh:" + email);
		}
		else if ("refresh_token".equals(form.get("grant_type")) && this.grants.contains(form.get("refresh_token"))) {
			email = form.get("refresh_token").substring("refresh:".length());
		}
		else {
			respond(exchange, 400, Map.of("error", "invalid_grant", "error_description", "Token has been revoked."));
			return;
		}
		body.put("access_token", "access:" + email + ":" + (++this.accessTokens));
		body.put("expires_in", 3599);
		body.put("token_type", "Bearer");
		respond(exchange, 200, body);
	}

	private synchronized void userinfo(HttpExchange exchange) throws IOException {
		String email = account(exchange);
		if (email != null) {
			respond(exchange, 200, Map.of("sub", "sub-" + email, "email", email));
		}
	}

	private synchronized void revoke(HttpExchange exchange) throws IOException {
		Map<String, String> form = form(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
		this.revoked.add(form.get("token"));
		this.grants.remove(form.get("token"));
		respond(exchange, 200, Map.of());
	}

	private synchronized void calendarList(HttpExchange exchange) throws IOException {
		String email = account(exchange);
		if (email != null) {
			respond(exchange, 200, Map.of("items", this.calendars.getOrDefault(email, List.of())));
		}
	}

	/** Routes /calendars/{calendar}/events and /calendars/{calendar}/events/{event} by method. */
	private synchronized void events(HttpExchange exchange) throws IOException {
		String email = account(exchange);
		if (email == null) {
			return;
		}
		String[] parts = exchange.getRequestURI().getRawPath().substring("/calendar/v3/calendars/".length()).split("/");
		String calendarId = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
		String eventId = (parts.length > 2) ? URLDecoder.decode(parts[2], StandardCharsets.UTF_8) : null;
		Map<String, Versioned> stored = this.events.get(calendarId);
		if (stored == null) {
			respond(exchange, 404, Map.of("error", Map.of("code", 404)));
			return;
		}
		String method = exchange.getRequestMethod();
		if (method.equals("GET")) {
			eventList(exchange, stored);
			return;
		}
		this.writes.add(method + " " + calendarId + ((eventId != null) ? "/" + eventId : ""));
		boolean readOnly = this.calendars.getOrDefault(email, List.of())
			.stream()
			.anyMatch(calendar -> calendar.get("id").equals(calendarId) && calendar.get("accessRole").equals("reader"));
		if (readOnly) {
			respond(exchange, 403, Map.of("error", Map.of("code", 403, "message", "Forbidden")));
			return;
		}
		@SuppressWarnings("unchecked")
		Map<String, Object> body = method.equals("DELETE") ? Map.of()
				: JSON.readValue(exchange.getRequestBody().readAllBytes(), Map.class);
		if (method.equals("POST")) {
			Map<String, Object> created = withoutNulls(body);
			String id = "created" + (++this.created);
			created.put("id", id);
			created.put("iCalUID", id + "@google.com");
			event(calendarId, created);
			respond(exchange, 200, stored.get(id).event());
			return;
		}
		Versioned existing = stored.get(eventId);
		Map<String, Object> base;
		if (existing != null && !"cancelled".equals(existing.event().get("status"))) {
			String expected = exchange.getRequestHeaders().getFirst("If-Match");
			if (expected != null && !expected.equals(existing.event().get("etag"))) {
				respond(exchange, 412, Map.of("error", Map.of("code", 412, "message", "Precondition Failed")));
				return;
			}
			base = existing.event();
		}
		else {
			// An occurrence of a repeating event that has no exception yet: "<repeating event>_<start>".
			int separator = eventId.lastIndexOf('_');
			Versioned series = (existing == null && separator > 0) ? stored.get(eventId.substring(0, separator)) : null;
			if (series == null || !series.event().containsKey("recurrence")) {
				respond(exchange, 404, Map.of("error", Map.of("code", 404, "message", "Not Found")));
				return;
			}
			base = occurrence(series.event(), eventId, eventId.substring(separator + 1));
		}
		if (method.equals("DELETE")) {
			if (base.containsKey("recurringEventId")) {
				Map<String, Object> cancelled = new LinkedHashMap<>();
				cancelled.put("id", eventId);
				cancelled.put("status", "cancelled");
				cancelled.put("recurringEventId", base.get("recurringEventId"));
				cancelled.put("originalStartTime", base.get("originalStartTime"));
				stored.put(eventId, new Versioned(cancelled, ++this.version));
			}
			else {
				cancel(calendarId, eventId);
			}
			exchange.sendResponseHeaders(204, -1);
			exchange.close();
			return;
		}
		Map<String, Object> patched = new LinkedHashMap<>(base);
		body.forEach((key, value) -> {
			if (value == null) {
				patched.remove(key);
			}
			else if (value instanceof Map<?, ?> nested) {
				patched.put(key, withoutNulls(nested));
			}
			else {
				patched.put(key, value);
			}
		});
		event(calendarId, patched);
		respond(exchange, 200, stored.get(eventId).event());
	}

	/** What Google returns for one occurrence of a repeating event: the event's content at that occurrence's time. */
	private static Map<String, Object> occurrence(Map<String, Object> series, String id, String stamp) {
		Map<String, Object> occurrence = new LinkedHashMap<>(series);
		occurrence.remove("recurrence");
		occurrence.put("id", id);
		occurrence.put("recurringEventId", series.get("id"));
		@SuppressWarnings("unchecked")
		Map<String, Object> seriesStart = (Map<String, Object>) series.get("start");
		@SuppressWarnings("unchecked")
		Map<String, Object> seriesEnd = (Map<String, Object>) series.get("end");
		if (stamp.length() == 8) {
			java.time.LocalDate start = java.time.LocalDate.parse(stamp, java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
			long days = java.time.temporal.ChronoUnit.DAYS.between(
					java.time.LocalDate.parse((String) seriesStart.get("date")),
					java.time.LocalDate.parse((String) seriesEnd.get("date")));
			occurrence.put("start", Map.of("date", start.toString()));
			occurrence.put("end", Map.of("date", start.plusDays(days).toString()));
			occurrence.put("originalStartTime", Map.of("date", start.toString()));
		}
		else {
			java.time.Instant start = java.time.LocalDateTime
				.parse(stamp, java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'"))
				.toInstant(java.time.ZoneOffset.UTC);
			java.time.Duration length = java.time.Duration.between(
					java.time.OffsetDateTime.parse((String) seriesStart.get("dateTime")),
					java.time.OffsetDateTime.parse((String) seriesEnd.get("dateTime")));
			Object zone = seriesStart.get("timeZone");
			occurrence.put("start", Map.of("dateTime", start.toString(), "timeZone", zone));
			occurrence.put("end", Map.of("dateTime", start.plus(length).toString(), "timeZone", zone));
			occurrence.put("originalStartTime", Map.of("dateTime", start.toString(), "timeZone", zone));
		}
		return occurrence;
	}

	private static Map<String, Object> withoutNulls(Map<?, ?> map) {
		Map<String, Object> clean = new LinkedHashMap<>();
		map.forEach((key, value) -> {
			if (value instanceof Map<?, ?> nested) {
				clean.put((String) key, withoutNulls(nested));
			}
			else if (value != null) {
				clean.put((String) key, value);
			}
		});
		return clean;
	}

	private void eventList(HttpExchange exchange, Map<String, Versioned> stored) throws IOException {
		Map<String, String> query = form(exchange.getRequestURI().getRawQuery());
		String syncToken = query.get("syncToken");
		int page = Integer.parseInt(query.getOrDefault("pageToken", "0"));
		if (page == 0) {
			this.eventListings.add((syncToken != null) ? syncToken : "");
		}
		if (syncToken != null && this.forgetSyncTokens) {
			respond(exchange, 410, Map.of("error", Map.of("code", 410, "message", "Sync token is no longer valid")));
			return;
		}
		int since = (syncToken != null) ? Integer.parseInt(syncToken.substring(1)) : -1;
		List<Map<String, Object>> matching = stored.values().stream().filter(versioned -> {
			boolean cancelled = "cancelled".equals(versioned.event().get("status"));
			if (syncToken != null) {
				return versioned.version() > since;
			}
			// From scratch, Google leaves out deleted events but keeps cancelled occurrences of repeating ones.
			return !cancelled || versioned.event().containsKey("recurringEventId");
		}).map(Versioned::event).toList();
		Map<String, Object> body = new LinkedHashMap<>();
		int from = page * PAGE_SIZE;
		int to = Math.min(from + PAGE_SIZE, matching.size());
		body.put("items", matching.subList(Math.min(from, matching.size()), to));
		if (to < matching.size()) {
			body.put("nextPageToken", String.valueOf(page + 1));
		}
		else {
			body.put("nextSyncToken", "t" + this.version);
		}
		respond(exchange, 200, body);
	}

	/** The account an access token belongs to, or null after answering 401. */
	private String account(HttpExchange exchange) throws IOException {
		String header = exchange.getRequestHeaders().getFirst("Authorization");
		if (header != null && header.startsWith("Bearer access:")) {
			String email = header.substring("Bearer access:".length(), header.lastIndexOf(':'));
			if (this.grants.contains("refresh:" + email)) {
				return email;
			}
		}
		respond(exchange, 401, Map.of("error", Map.of("code", 401)));
		return null;
	}

	private static Map<String, String> form(String encoded) {
		Map<String, String> form = new HashMap<>();
		if (encoded == null || encoded.isEmpty()) {
			return form;
		}
		for (String pair : encoded.split("&")) {
			String[] parts = pair.split("=", 2);
			form.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
					(parts.length > 1) ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
		}
		return form;
	}

	private static void respond(HttpExchange exchange, int status, Object body) throws IOException {
		byte[] bytes = JSON.writeValueAsBytes(body);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}

}
