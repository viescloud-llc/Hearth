package com.viescloud.hearth.connection;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.viescloud.hearth.connection.GoogleOAuthClient.Account;
import com.viescloud.hearth.connection.GoogleOAuthClient.GrantRevokedException;
import com.viescloud.hearth.connection.GoogleOAuthClient.Tokens;
import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.household.Households.Membership;
import com.viescloud.hearth.identity.Notifications;
import com.viescloud.hearth.instance.InstanceSettings;
import com.viescloud.hearth.instance.SecretCipher;
import com.viescloud.hearth.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Connections to external accounts: who owns them, their credentials, and access tokens for using them. */
@Service
public class Connections {

	public static final String GOOGLE = "google";

	private static final Logger log = LoggerFactory.getLogger(Connections.class);

	private static final String COLUMNS = "id, owner_user_id, owner_household_id, provider, account_id, account_label, state";

	private final JdbcTemplate jdbc;

	private final SecretCipher cipher;

	private final InstanceSettings settings;

	private final GoogleOAuthClient google;

	private final Households households;

	private final Notifications notifications;

	private final ApplicationEventPublisher events;

	private final Map<UUID, CachedToken> accessTokens = new ConcurrentHashMap<>();

	Connections(JdbcTemplate jdbc, SecretCipher cipher, InstanceSettings settings, GoogleOAuthClient google,
			Households households, Notifications notifications, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.cipher = cipher;
		this.settings = settings;
		this.google = google;
		this.households = households;
		this.notifications = notifications;
		this.events = events;
	}

	private record CachedToken(String token, Instant expiresAt) {
	}

	// ---- For other modules

	public Optional<Connection> find(UUID connectionId) {
		return this.jdbc.query("select " + COLUMNS + " from connection where id = ?", Connections::map, connectionId)
			.stream()
			.findFirst();
	}

	public List<Connection> active() {
		return this.jdbc.query("select " + COLUMNS + " from connection where state = 'ACTIVE' order by created_at",
				Connections::map);
	}

	/** The connections that belong to the user personally, not to a household. */
	public List<Connection> ownedBy(UUID userId) {
		return this.jdbc.query("select " + COLUMNS + " from connection where owner_user_id = ? order by created_at",
				Connections::map, userId);
	}

	/** The connections that belong to a household. */
	public List<Connection> ownedByHousehold(UUID householdId) {
		return this.jdbc.query(
				"select " + COLUMNS + " from connection where owner_household_id = ? order by created_at",
				Connections::map, householdId);
	}

	/** Whether the user may manage the connection: it is their own, or they manage the household that owns it. */
	public boolean canManage(Connection connection, UUID userId) {
		if (!connection.householdOwned()) {
			return connection.ownerUserId().equals(userId);
		}
		return this.households.membership(connection.ownerHouseholdId(), userId)
			.map(membership -> membership.role().canManage())
			.orElse(false);
	}

	/** Fails as if the connection did not exist when the user may not manage it. */
	public Connection requireManaged(UUID connectionId, UUID userId) {
		return find(connectionId).filter(connection -> canManage(connection, userId))
			.orElseThrow(() -> ApiException.notFound("no-such-connection", "That connection does not exist."));
	}

	/**
	 * A token for calling the provider on behalf of the connection, valid for at least a minute.
	 * @throws ConnectionUnavailableException when the provider has withdrawn access
	 */
	public String accessToken(UUID connectionId) {
		CachedToken cached = this.accessTokens.get(connectionId);
		if (cached != null && cached.expiresAt().isAfter(Instant.now().plusSeconds(60))) {
			return cached.token();
		}
		Connection connection = find(connectionId).orElseThrow(ConnectionUnavailableException::new);
		if (connection.state() != ConnectionState.ACTIVE) {
			throw new ConnectionUnavailableException();
		}
		String refreshToken = this.cipher
			.decrypt(this.jdbc.queryForObject("select credentials from connection where id = ?", String.class,
					connectionId));
		try {
			Tokens tokens = this.google.refresh(clientId(), clientSecret(), refreshToken);
			this.accessTokens.put(connectionId,
					new CachedToken(tokens.accessToken(), Instant.now().plus(tokens.validFor())));
			return tokens.accessToken();
		}
		catch (GrantRevokedException ex) {
			markNeedsAttention(connection);
			throw new ConnectionUnavailableException();
		}
	}

	/** Forgets the cached token, for when the provider rejected it before its stated expiry. */
	public void discardAccessToken(UUID connectionId) {
		this.accessTokens.remove(connectionId);
	}

	// ---- Connecting

	/** Everything the user may manage: their own connections and those of households they manage. */
	List<Connection> manageableBy(UUID userId) {
		List<Connection> result = new ArrayList<>(this.jdbc.query(
				"select " + COLUMNS + " from connection where owner_user_id = ? order by created_at", Connections::map,
				userId));
		for (Membership membership : this.households.membershipsOf(userId)) {
			if (membership.role().canManage()) {
				result.addAll(this.jdbc.query(
						"select " + COLUMNS + " from connection where owner_household_id = ? order by created_at",
						Connections::map, membership.householdId()));
			}
		}
		return result;
	}

	/** Checks that a connection may be started for this owner and returns Google's consent address. */
	String startGoogle(UUID userId, UUID householdId, String state) {
		if (!this.settings.googleConfigured()) {
			throw ApiException.conflict("google-not-configured",
					"Google is not set up on this instance yet. Ask the instance admin to enter the Google details.");
		}
		if (householdId != null) {
			this.households.requireManager(householdId, userId);
		}
		return this.google.authorizationUrl(clientId(), redirectUri(), state);
	}

	/** Completes the flow with the code Google sent back, storing or renewing the connection. */
	@Transactional
	Connection completeGoogle(UUID userId, UUID householdId, String code) {
		if (householdId != null) {
			this.households.requireManager(householdId, userId);
		}
		Tokens tokens = this.google.exchangeCode(clientId(), clientSecret(), redirectUri(), code);
		Account account = this.google.account(tokens.accessToken());
		String ownerColumn = (householdId != null) ? "owner_household_id" : "owner_user_id";
		UUID ownerId = (householdId != null) ? householdId : userId;
		Optional<UUID> existing = this.jdbc
			.queryForList("select id from connection where provider = ? and account_id = ? and " + ownerColumn + " = ?",
					UUID.class, GOOGLE, account.id(), ownerId)
			.stream()
			.findFirst();
		UUID id;
		if (existing.isPresent()) {
			id = existing.get();
			if (tokens.refreshToken() != null) {
				this.jdbc.update("update connection set credentials = ? where id = ?",
						this.cipher.encrypt(tokens.refreshToken()), id);
			}
			this.jdbc.update(
					"update connection set state = 'ACTIVE', account_label = ?, updated_at = now() where id = ?",
					account.email(), id);
		}
		else {
			if (tokens.refreshToken() == null) {
				throw ApiException.badRequest("no-offline-access",
						"Google did not grant lasting access. Remove Hearth from your Google account's connected apps and try again.");
			}
			id = UUID.randomUUID();
			this.jdbc.update("insert into connection (id, " + ownerColumn
					+ ", provider, account_id, account_label, credentials, state) values (?, ?, ?, ?, ?, ?, 'ACTIVE')",
					id, ownerId, GOOGLE, account.id(), account.email(), this.cipher.encrypt(tokens.refreshToken()));
		}
		this.accessTokens.put(id, new CachedToken(tokens.accessToken(), Instant.now().plus(tokens.validFor())));
		this.events.publishEvent(new ConnectionEstablished(id));
		return find(id).orElseThrow();
	}

	/** Removes the connection and, through the database, everything copied from it. */
	@Transactional
	void disconnect(UUID connectionId, UUID userId) {
		Connection connection = requireManaged(connectionId, userId);
		String credentials = this.jdbc.queryForObject("select credentials from connection where id = ?", String.class,
				connectionId);
		this.jdbc.update("delete from connection where id = ?", connectionId);
		this.accessTokens.remove(connectionId);
		this.events.publishEvent(new ConnectionRemoved(connectionId));
		try {
			this.google.revoke(this.cipher.decrypt(credentials));
		}
		catch (RuntimeException ex) {
			log.warn("Could not revoke access at Google for {}; the stored token has been deleted regardless: {}",
					connection.accountLabel(), ex.toString());
		}
	}

	private void markNeedsAttention(Connection connection) {
		int changed = this.jdbc.update(
				"update connection set state = 'NEEDS_ATTENTION', updated_at = now() where id = ? and state = 'ACTIVE'",
				connection.id());
		this.accessTokens.remove(connection.id());
		if (changed == 0) {
			return;
		}
		String message = "Hearth can no longer reach the Google account " + connection.accountLabel()
				+ ". Connect it again to keep its calendars up to date.";
		List<UUID> recipients = connection.householdOwned()
				? this.households.managerUserIds(connection.ownerHouseholdId()) : List.of(connection.ownerUserId());
		recipients.forEach(recipient -> this.notifications.notify(recipient, message));
	}

	private String clientId() {
		return this.settings.googleClientId().orElseThrow();
	}

	private String clientSecret() {
		return this.settings.googleClientSecret().orElseThrow();
	}

	/** Built from the saved base URL only, never from the request, because Google requires an exact match. */
	private String redirectUri() {
		return this.settings.baseUrl().orElseThrow() + ConnectionController.CALLBACK_PATH;
	}

	private static Connection map(ResultSet row, int index) throws SQLException {
		return new Connection(row.getObject("id", UUID.class), row.getObject("owner_user_id", UUID.class),
				row.getObject("owner_household_id", UUID.class), row.getString("provider"), row.getString("account_id"),
				row.getString("account_label"), ConnectionState.valueOf(row.getString("state")));
	}

}
