package com.viescloud.hearth.household;

import java.util.UUID;

/** Published when a household is deleted, after a {@link MembershipEnded} for each of its users. */
public record HouseholdDeleted(UUID householdId) {
}
