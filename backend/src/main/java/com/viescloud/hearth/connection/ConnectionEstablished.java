package com.viescloud.hearth.connection;

import java.util.UUID;

/** Published when an account is connected or reconnected and its credentials work. */
public record ConnectionEstablished(UUID connectionId) {
}
