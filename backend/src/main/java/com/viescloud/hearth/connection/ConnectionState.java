package com.viescloud.hearth.connection;

public enum ConnectionState {

	ACTIVE,
	/** The provider no longer accepts the stored credentials; the owner has to connect again. */
	NEEDS_ATTENTION

}
