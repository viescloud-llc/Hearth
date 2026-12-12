package com.viescloud.hearth.connection;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.household.MembershipEnded;
import com.viescloud.hearth.web.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sharing: the one mechanism by which anything from a connection becomes visible to a household.
 * It knows nothing about what a resource is, so every kind of connected service reuses it.
 */
@Service
public class Shares {

	private static final String COLUMNS = "resource_id, connection_id, household_id, permission, tagged_profile_id";

	private final JdbcTemplate jdbc;

	private final Connections connections;

	private final Households households;

	private final ApplicationEventPublisher events;

	/** Published when what a household can see through sharing has changed. */
	public record SharesChanged(UUID householdId) {
	}

	Shares(JdbcTemplate jdbc, Connections connections, Households households, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.connections = connections;
		this.households = households;
		this.events = events;
	}

	public List<Share> ofResource(UUID resourceId) {
		return this.jdbc.query("select " + COLUMNS + " from share where resource_id = ? order by created_at",
				Shares::map, resourceId);
	}

	public List<Share> withHousehold(UUID householdId) {
		return this.jdbc.query("select " + COLUMNS + " from share where household_id = ? order by created_at",
				Shares::map, householdId);
	}

	/**
	 * Shares a resource with a household, or changes an existing share. Only whoever manages the
	 * connection may share from it: a person's own connection goes to households they belong to, a
	 * household's connection only to that household.
	 */
	@Transactional
	public Share put(UUID connectionId, UUID resourceId, UUID actorUserId, UUID householdId,
			SharePermission permission, UUID taggedProfileId) {
		Connection connection = this.connections.requireManaged(connectionId, actorUserId);
		requireEligible(connection, actorUserId, householdId);
		if (taggedProfileId != null && !this.households.hasProfile(householdId, taggedProfileId)) {
			throw ApiException.badRequest("no-such-profile", "That profile is not in this household.");
		}
		this.jdbc.update("""
				insert into share (id, connection_id, resource_id, household_id, permission, tagged_profile_id)
				values (?, ?, ?, ?, ?, ?)
				on conflict (resource_id, household_id) do update set
				    permission = excluded.permission, tagged_profile_id = excluded.tagged_profile_id
				""", UUID.randomUUID(), connectionId, resourceId, householdId, permission.name(), taggedProfileId);
		this.events.publishEvent(new SharesChanged(householdId));
		return new Share(resourceId, connectionId, householdId, permission, taggedProfileId);
	}

	@Transactional
	public void remove(UUID connectionId, UUID resourceId, UUID actorUserId, UUID householdId) {
		this.connections.requireManaged(connectionId, actorUserId);
		this.jdbc.update("delete from share where resource_id = ? and household_id = ?", resourceId, householdId);
		this.events.publishEvent(new SharesChanged(householdId));
	}

	/** For when the resource itself is gone. */
	@Transactional
	public void removeAllOf(UUID resourceId) {
		List<Share> gone = ofResource(resourceId);
		this.jdbc.update("delete from share where resource_id = ?", resourceId);
		gone.forEach(share -> this.events.publishEvent(new SharesChanged(share.householdId())));
	}

	/** The households a connection's resources may be shared with by this user. */
	public List<UUID> eligibleHouseholds(Connection connection, UUID userId) {
		if (connection.householdOwned()) {
			return List.of(connection.ownerHouseholdId());
		}
		return this.households.membershipsOf(userId).stream().map(Households.Membership::householdId).toList();
	}

	/** Whoever leaves a household takes what they shared with it along. */
	@EventListener
	@Transactional
	void onMembershipEnded(MembershipEnded event) {
		this.jdbc.update("""
				delete from share where household_id = ?
				    and connection_id in (select id from connection where owner_user_id = ?)
				""", event.householdId(), event.userId());
		this.events.publishEvent(new SharesChanged(event.householdId()));
	}

	private void requireEligible(Connection connection, UUID userId, UUID householdId) {
		if (!eligibleHouseholds(connection, userId).contains(householdId)) {
			// Covers both a household the person is not in and one that does not exist.
			throw ApiException.notFound("no-such-household", connection.householdOwned()
					? "A household's connection can be shared only with that household."
					: "That household does not exist.");
		}
	}

	private static Share map(ResultSet row, int index) throws SQLException {
		return new Share(row.getObject("resource_id", UUID.class), row.getObject("connection_id", UUID.class),
				row.getObject("household_id", UUID.class), SharePermission.valueOf(row.getString("permission")),
				row.getObject("tagged_profile_id", UUID.class));
	}

}
