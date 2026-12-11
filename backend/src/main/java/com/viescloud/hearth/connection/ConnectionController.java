package com.viescloud.hearth.connection;

import java.io.Serializable;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpSession;

import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.identity.AuthenticatedUser;
import com.viescloud.hearth.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/connections")
@Tag(name = "connections")
class ConnectionController {

	static final String CALLBACK_PATH = "/api/connections/google/callback";

	private static final Logger log = LoggerFactory.getLogger(ConnectionController.class);

	private static final String PENDING = "hearth.google.pending-authorization";

	private final Connections connections;

	private final Households households;

	private final SecureRandom random = new SecureRandom();

	ConnectionController(Connections connections, Households households) {
		this.connections = connections;
		this.households = households;
	}

	/** What the session remembers between sending someone to Google and Google sending them back. */
	record PendingAuthorization(String state, UUID householdId) implements Serializable {
	}

	@Schema(requiredProperties = { "id", "provider", "accountLabel", "state" })
	record ConnectionView(UUID id, String provider,
			@Schema(description = "The account's address at the provider") String accountLabel, ConnectionState state,
			@Schema(description = "Present when a household owns the connection") UUID householdId,
			String householdName) {
	}

	@GetMapping
	@Operation(operationId = "listConnections",
			summary = "The connections the signed-in user manages: their own and those of households they manage")
	List<ConnectionView> list(@AuthenticationPrincipal AuthenticatedUser user) {
		return this.connections.manageableBy(user.id()).stream().map(this::view).toList();
	}

	record StartRequest(
			@Schema(description = "Connect on behalf of this household (owner and maintainers); absent connects for oneself") UUID householdId) {
	}

	@Schema(requiredProperties = "authorizationUrl")
	record StartResponse(@Schema(description = "Send the browser here to ask for consent") String authorizationUrl) {
	}

	@PostMapping("/google/start")
	@Operation(operationId = "startGoogleConnection",
			summary = "Begin connecting a Google account; returns the address of Google's consent page")
	StartResponse start(@AuthenticationPrincipal AuthenticatedUser user, @RequestBody StartRequest body,
			HttpSession session) {
		byte[] bytes = new byte[32];
		this.random.nextBytes(bytes);
		String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		String url = this.connections.startGoogle(user.id(), body.householdId(), state);
		session.setAttribute(PENDING, new PendingAuthorization(state, body.householdId()));
		return new StartResponse(url);
	}

	/**
	 * Where Google sends the browser back. Always answers with a redirect to the connections page,
	 * which shows the outcome.
	 */
	@Hidden
	@GetMapping("/google/callback")
	ResponseEntity<Void> callback(@AuthenticationPrincipal AuthenticatedUser user,
			@RequestParam(required = false) String code, @RequestParam(required = false) String state,
			@RequestParam(required = false) String error, HttpSession session) {
		PendingAuthorization pending = (PendingAuthorization) session.getAttribute(PENDING);
		session.removeAttribute(PENDING);
		// The state proves this answer belongs to a request this same session started.
		if (pending == null || state == null || !MessageDigest.isEqual(pending.state().getBytes(StandardCharsets.UTF_8),
				state.getBytes(StandardCharsets.UTF_8))) {
			return outcome("state-mismatch");
		}
		if (error != null || code == null) {
			return outcome("access_denied".equals(error) ? "declined" : "failed");
		}
		try {
			this.connections.completeGoogle(user.id(), pending.householdId(), code);
			return outcome("connected");
		}
		catch (ApiException ex) {
			return outcome(ex.getCode());
		}
		catch (RuntimeException ex) {
			log.warn("Connecting a Google account failed", ex);
			return outcome("failed");
		}
	}

	@DeleteMapping("/{connectionId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "disconnect",
			summary = "Remove a connection, withdraw Hearth's access at the provider and delete everything copied from it")
	void disconnect(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID connectionId) {
		this.connections.disconnect(connectionId, user.id());
	}

	private static ResponseEntity<Void> outcome(String result) {
		return ResponseEntity.status(HttpStatus.FOUND).location(URI.create("/connections?result=" + result)).build();
	}

	private ConnectionView view(Connection connection) {
		String householdName = connection.householdOwned()
				? this.households.nameOf(connection.ownerHouseholdId()).orElse(null) : null;
		return new ConnectionView(connection.id(), connection.provider(), connection.accountLabel(),
				connection.state(), connection.ownerHouseholdId(), householdName);
	}

}
