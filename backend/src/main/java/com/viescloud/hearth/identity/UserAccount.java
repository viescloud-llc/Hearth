package com.viescloud.hearth.identity;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/** A login account as other modules and the API see it. Never carries the password. */
@Schema(requiredProperties = { "id", "username", "displayName", "instanceAdmin" })
public record UserAccount(UUID id, String username, String displayName, boolean instanceAdmin) {
}
