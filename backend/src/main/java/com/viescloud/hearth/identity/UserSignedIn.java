package com.viescloud.hearth.identity;

import java.util.UUID;

/** Published when a user signs in fully, with their password (or by creating their account). */
public record UserSignedIn(UUID userId) {
}
