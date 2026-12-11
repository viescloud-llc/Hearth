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

	private record Versioned(Map<String, Object> event, int version) {
	}

	private FakeGoogle() {
		try {
			this.server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
		this.server.createContext("/token", this::token);
		this.server.createContext("/userinfo", this::userinfo);
		this.server.createContext("/revoke", this::revoke);
		this.server.createContext("/calendar/v3/users/me/calendarList", this::calendarList);
		this.server.createContext("/calendar/v3/calendars/", this::eventList);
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
		this.forgetSyncTokens = false;
	}

	// ---- What tests arrange

	public synchronized void calendar(String email, String id, String name, String accessRole, boolean primary) {
		Map<String, Object> calendar = new LinkedHashMap<>();
		calendar.put("id", id);
		calendar.put("summary", name);
		calendar.put("backgroundColor", "#16a765");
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

	private synchronized void eventList(HttpExchange exchange) throws IOException {
		if (account(exchange) == null) {
			return;
		}
		String path = exchange.getRequestURI().getPath();
		String calendarId = URLDecoder.decode(
				path.substring("/calendar/v3/calendars/".length(), path.length() - "/events".length()),
				StandardCharsets.UTF_8);
		Map<String, String> query = form(exchange.getRequestURI().getRawQuery());
		Map<String, Versioned> stored = this.events.get(calendarId);
		if (stored == null) {
			respond(exchange, 404, Map.of("error", Map.of("code", 404)));
			return;
		}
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
