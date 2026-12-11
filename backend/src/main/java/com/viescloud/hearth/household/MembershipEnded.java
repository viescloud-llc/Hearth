package com.viescloud.hearth.household;

import java.util.UUID;

/**
 * Published when a user stops being part of a household: they left, were removed, or the household
 * was deleted. Whatever that user shared with the household must end with it.
 */
public record MembershipEnded(UUID householdId, UUID userId) {
}
