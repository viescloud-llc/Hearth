package com.viescloud.hearth.connection;

import com.viescloud.hearth.web.ApiException;
import org.springframework.http.HttpStatus;

/** The provider refused the stored credentials: access was revoked or has expired. */
public class ConnectionUnavailableException extends ApiException {

	public ConnectionUnavailableException() {
		super(HttpStatus.CONFLICT, "connection-needs-attention",
				"This account's access has been withdrawn. Connect it again to continue.");
	}

}
