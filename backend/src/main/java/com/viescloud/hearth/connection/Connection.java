package com.viescloud.hearth.connection;

import java.util.UUID;

/** A link to one external account, owned by a user or by a household. Never carries credentials. */
public record Connection(UUID id, UUID ownerUserId, UUID ownerHouseholdId, String provider, String accountId,
		String accountLabel, ConnectionState state) {

	public boolean householdOwned() {
		return this.ownerHouseholdId != null;
	}

}
