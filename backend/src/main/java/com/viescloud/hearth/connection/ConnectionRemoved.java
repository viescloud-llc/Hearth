package com.viescloud.hearth.connection;

import java.util.UUID;

/** Published when a connection is removed; everything copied through it is already gone. */
public record ConnectionRemoved(UUID connectionId) {
}
