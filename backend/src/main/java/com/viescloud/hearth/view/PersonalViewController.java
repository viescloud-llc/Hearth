package com.viescloud.hearth.view;

import java.time.Instant;
import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.viescloud.hearth.calendar.Occurrence;
import com.viescloud.hearth.identity.AuthenticatedUser;
import com.viescloud.hearth.view.Views.Configuration;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/views/personal")
@Tag(name = "views")
class PersonalViewController {

	private final Views views;

	PersonalViewController(Views views) {
		this.views = views;
	}

	@GetMapping
	@Operation(operationId = "getPersonalView",
			summary = "The signed-in user's own view: its settings and every calendar it could show")
	Configuration get(@AuthenticationPrincipal AuthenticatedUser user) {
		return this.views.personal(user.id());
	}

	@PutMapping
	@Operation(operationId = "updatePersonalView", summary = "Change the personal view's settings or calendar selection")
	Configuration update(@AuthenticationPrincipal AuthenticatedUser user, @RequestBody Views.Update body) {
		return this.views.updatePersonal(user.id(), body);
	}

	@GetMapping("/events")
	@Operation(operationId = "listPersonalViewEvents",
			summary = "What the personal view shows between two moments, repeating events expanded")
	List<Occurrence> events(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam Instant from,
			@RequestParam Instant to) {
		return this.views.personalEvents(user.id(), from, to);
	}

}
