package com.viescloud.hearth.identity;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
@Tag(name = "notifications")
class NotificationController {

	private final Notifications notifications;

	NotificationController(Notifications notifications) {
		this.notifications = notifications;
	}

	@GetMapping
	@Operation(operationId = "listNotifications", summary = "The signed-in user's recent notifications, newest first")
	List<Notifications.Notice> list(@AuthenticationPrincipal AuthenticatedUser user) {
		return this.notifications.recent(user.id());
	}

	@PostMapping("/read")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(operationId = "markNotificationsRead", summary = "Mark all of the user's notifications as read")
	void markAllRead(@AuthenticationPrincipal AuthenticatedUser user) {
		this.notifications.markAllRead(user.id());
	}

}
