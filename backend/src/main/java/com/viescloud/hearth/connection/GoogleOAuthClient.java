package com.viescloud.hearth.connection;

import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/** Google's side of the OAuth flow: the consent address, and the token, account and revocation calls. */
@Component
class GoogleOAuthClient {

	/** Read and write events on all of the account's calendars, plus the address to label the connection with. */
	static final String SCOPES = "openid email https://www.googleapis.com/auth/calendar";

	private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
	};

	private final RestClient http = RestClient.create();

	private final String authUri;

	private final String tokenUri;

	private final String revokeUri;

	private final String userinfoUri;

	GoogleOAuthClient(@Value("${hearth.google.auth-uri}") String authUri,
			@Value("${hearth.google.token-uri}") String tokenUri,
			@Value("${hearth.google.revoke-uri}") String revokeUri,
			@Value("${hearth.google.userinfo-uri}") String userinfoUri) {
		this.authUri = authUri;
		this.tokenUri = tokenUri;
		this.revokeUri = revokeUri;
		this.userinfoUri = userinfoUri;
	}

	record Tokens(String accessToken, Duration validFor, String refreshToken) {
	}

	record Account(String id, String email) {
	}

	/** Thrown when Google says the grant behind a refresh token is gone. */
	static class GrantRevokedException extends RuntimeException {

	}

	String authorizationUrl(String clientId, String redirectUri, String state) {
		return UriComponentsBuilder.fromUriString(this.authUri)
			.queryParam("client_id", clientId)
			.queryParam("redirect_uri", redirectUri)
			.queryParam("response_type", "code")
			.queryParam("scope", SCOPES)
			// Offline access with a forced consent screen is what makes Google issue a refresh token.
			.queryParam("access_type", "offline")
			.queryParam("prompt", "consent")
			.queryParam("include_granted_scopes", "true")
			.queryParam("state", state)
			.encode()
			.build()
			.toUriString();
	}

	Tokens exchangeCode(String clientId, String clientSecret, String redirectUri, String code) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "authorization_code");
		form.add("code", code);
		form.add("redirect_uri", redirectUri);
		return token(clientId, clientSecret, form);
	}

	Tokens refresh(String clientId, String clientSecret, String refreshToken) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "refresh_token");
		form.add("refresh_token", refreshToken);
		try {
			return token(clientId, clientSecret, form);
		}
		catch (HttpClientErrorException ex) {
			if (ex.getResponseBodyAsString().contains("invalid_grant")) {
				throw new GrantRevokedException();
			}
			throw ex;
		}
	}

	Account account(String accessToken) {
		Map<String, Object> info = this.http.get()
			.uri(this.userinfoUri)
			.headers(headers -> headers.setBearerAuth(accessToken))
			.retrieve()
			.body(JSON);
		String id = String.valueOf(info.get("sub"));
		Object email = info.get("email");
		return new Account(id, (email != null) ? email.toString() : id);
	}

	/** Tells Google to forget the grant. Failure is not fatal: the stored token is deleted either way. */
	void revoke(String refreshToken) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("token", refreshToken);
		this.http.post()
			.uri(this.revokeUri)
			.contentType(MediaType.APPLICATION_FORM_URLENCODED)
			.body(form)
			.retrieve()
			.toBodilessEntity();
	}

	private Tokens token(String clientId, String clientSecret, MultiValueMap<String, String> form) {
		form.add("client_id", clientId);
		form.add("client_secret", clientSecret);
		Map<String, Object> body = this.http.post()
			.uri(this.tokenUri)
			.contentType(MediaType.APPLICATION_FORM_URLENCODED)
			.body(form)
			.retrieve()
			.body(JSON);
		long seconds = (body.get("expires_in") instanceof Number number) ? number.longValue() : 3600;
		Object refreshToken = body.get("refresh_token");
		return new Tokens(String.valueOf(body.get("access_token")), Duration.ofSeconds(seconds),
				(refreshToken != null) ? refreshToken.toString() : null);
	}

}
