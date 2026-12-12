package com.viescloud.hearth.connection;

import java.util.UUID;

/** A household's permission on one resource of a connection. */
public record Share(UUID resourceId, UUID connectionId, UUID householdId, SharePermission permission,
		UUID taggedProfileId) {
}
