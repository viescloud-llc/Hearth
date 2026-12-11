package com.viescloud.hearth.identity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** In-app notices addressed to one user. */
@Service
public class Notifications {

	private static final int LISTED = 50;

	private final JdbcTemplate jdbc;

	Notifications(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Schema(name = "Notification", requiredProperties = { "id", "message", "createdAt", "read" })
	public record Notice(UUID id, String message, Instant createdAt, boolean read) {
	}

	@Transactional
	public void notify(UUID userId, String message) {
		this.jdbc.update("insert into notification (id, user_id, message) values (?, ?, ?)", UUID.randomUUID(), userId,
				message);
	}

	/** The user's most recent notices, newest first. */
	public List<Notice> recent(UUID userId) {
		return this.jdbc.query("""
				select id, message, created_at, read_at from notification
				where user_id = ? order by created_at desc, id limit ?
				""",
				(row, index) -> new Notice(row.getObject("id", UUID.class), row.getString("message"),
						row.getTimestamp("created_at").toInstant(), row.getTimestamp("read_at") != null),
				userId, LISTED);
	}

	@Transactional
	public void markAllRead(UUID userId) {
		this.jdbc.update("update notification set read_at = now() where user_id = ? and read_at is null", userId);
	}

}
