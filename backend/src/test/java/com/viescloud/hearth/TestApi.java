package com.viescloud.hearth;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import tools.jackson.databind.ObjectMapper;

/**
 * A browser-like client for tests: keeps cookies between calls and sends the CSRF token the way the
 * Angular application does. Each instance is a separate browser.
 */
public class TestApi {

	private static final ObjectMapper JSON = new ObjectMapper();

	private final CookieManager cookies = new CookieManager();

	private final HttpClient http = HttpClient.newBuilder().cookieHandler(this.cookies).build();

	private final String origin;

	public boolean sendCsrfToken = true;

	/** Sent with every request; for pretending to arrive through the reverse proxy. */
	public final Map<String, String> headers = new java.util.HashMap<>();

	public TestApi(int port) {
		this.origin = "http://localhost:" + port;
	}

	public record Response(int status, String body, HttpResponse<String> raw) {

		@SuppressWarnings("unchecked")
		public Map<String, Object> json() {
			return JSON.readValue(this.body, Map.class);
		}

		@SuppressWarnings("unchecked")
		public List<Map<String, Object>> jsonList() {
			return JSON.readValue(this.body, List.class);
		}

		public Object get(String field) {
			return json().get(field);
		}

	}

	public Response get(String path) {
		return send("GET", path, null);
	}

	public Response post(String path, Map<String, ?> body) {
		return send("POST", path, body);
	}

	public Response put(String path, Map<String, ?> body) {
		return send("PUT", path, body);
	}

	public Response delete(String path) {
		return send("DELETE", path, null);
	}

	/**
	 * Opens a server-sent event stream and returns the names of the events as they arrive.
	 * The connection stays open until the server closes it.
	 */
	public java.util.concurrent.BlockingQueue<String> stream(String path) {
		java.util.concurrent.BlockingQueue<String> events = new java.util.concurrent.LinkedBlockingQueue<>();
		HttpRequest request = HttpRequest.newBuilder(URI.create(this.origin + path))
			.header("Accept", "text/event-stream")
			.build();
		this.http.sendAsync(request, HttpResponse.BodyHandlers.ofLines()).thenAccept(response -> {
			if (response.statusCode() != 200) {
				events.add("status:" + response.statusCode());
				return;
			}
			try {
				response.body().filter(line -> line.startsWith("event:")).forEach(
						line -> events.add(line.substring("event:".length()).strip()));
			}
			catch (RuntimeException ex) {
				// The connection was cut.
			}
			events.add("closed");
		});
		return events;
	}

	public Optional<HttpCookie> cookie(String name) {
		return this.cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals(name)).findFirst();
	}

	private Response send(String method, String path, Map<String, ?> body) {
		try {
			boolean changes = !method.equals("GET");
			if (changes && this.sendCsrfToken && cookie("XSRF-TOKEN").isEmpty()) {
				send("GET", "/api/status", null);
			}
			HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.origin + path))
				.header("Accept", "application/json")
				.method(method, (body != null) ? BodyPublishers.ofString(JSON.writeValueAsString(body))
						: BodyPublishers.noBody());
			if (body != null) {
				request.header("Content-Type", "application/json");
			}
			this.headers.forEach(request::header);
			if (changes && this.sendCsrfToken) {
				cookie("XSRF-TOKEN").ifPresent(token -> request.header("X-XSRF-TOKEN", token.getValue()));
			}
			HttpResponse<String> response = this.http.send(request.build(), HttpResponse.BodyHandlers.ofString());
			return new Response(response.statusCode(), response.body(), response);
		}
		catch (Exception ex) {
			throw new IllegalStateException(method + " " + path + " failed", ex);
		}
	}

}
