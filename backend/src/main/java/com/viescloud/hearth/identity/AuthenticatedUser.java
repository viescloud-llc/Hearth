package com.viescloud.hearth.identity;

import java.io.Serializable;
import java.util.UUID;

import org.springframework.security.core.AuthenticatedPrincipal;

/**
 * What a session remembers about who is signed in: only the user's ID. Name, role and everything
 * else is read from the database when needed, so changes take effect at once.
 */
public record AuthenticatedUser(UUID id) implements AuthenticatedPrincipal, Serializable {

	@Override
	public String getName() {
		return this.id.toString();
	}

}
