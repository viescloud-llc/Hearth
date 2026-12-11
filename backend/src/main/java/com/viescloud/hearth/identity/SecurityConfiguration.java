package com.viescloud.hearth.identity;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, Users users) throws Exception {
		http.authorizeHttpRequests(requests -> requests
			// Readable or usable before signing in.
			.requestMatchers(HttpMethod.GET, "/api/status", "/api/openapi", "/api/openapi/**")
			.permitAll()
			.requestMatchers(HttpMethod.POST, "/api/setup", "/api/auth/login", "/api/auth/register")
			.permitAll()
			.requestMatchers("/actuator/health", "/actuator/health/**")
			.permitAll()
			// Instance administration: the role is read from the database on every request.
			.requestMatchers("/api/admin/**")
			.access((authentication, context) -> new AuthorizationDecision(
					authentication.get().getPrincipal() instanceof AuthenticatedUser user
							&& users.isInstanceAdmin(user.id())))
			.requestMatchers("/api/**", "/actuator/**")
			.authenticated()
			// Everything else is the frontend's own files and routes.
			.anyRequest()
			.permitAll());
		// The frontend reads the token from a cookie and sends it back in a header on every change.
		http.csrf(csrf -> csrf.spa());
		http.exceptionHandling(
				handling -> handling.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));
		http.logout(logout -> logout.logoutUrl("/api/auth/logout")
			.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)));
		http.formLogin(AbstractHttpConfigurer::disable);
		http.httpBasic(AbstractHttpConfigurer::disable);
		http.requestCache(AbstractHttpConfigurer::disable);
		return http.build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	/**
	 * Sign-in is handled by {@link AuthController}; this only stops Spring Boot from creating a
	 * default user with a generated password.
	 */
	@Bean
	AuthenticationManager authenticationManager() {
		return authentication -> {
			throw new BadCredentialsException("Not supported");
		};
	}

}
