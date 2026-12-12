package com.viescloud.hearth.view;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.viescloud.hearth.calendar.CalendarAccess.Level;
import com.viescloud.hearth.calendar.Occurrence;
import com.viescloud.hearth.household.Households;
import com.viescloud.hearth.identity.AuthenticatedUser;
import com.viescloud.hearth.view.Views.Configuration;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A household's family view, for its signed-in members. Kiosks reach the same view through their own API. */
@RestController
@RequestMapping("/api/households/{householdId}/view")
@Tag(name = "views")
class FamilyViewController {

	private final Views views;

	private final Households households;

	FamilyViewController(Views views, Households households) {
		this.views = views;
		this.households = households;
	}

	@GetMapping
	@Operation(operationId = "getFamilyView",
			summary = "A household's family view: its settings and every calendar shared with the household")
	Configuration get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId) {
		this.households.requireMember(householdId, user.id());
		return this.views.family(householdId);
	}

	@PutMapping
	@Operation(operationId = "updateFamilyView",
			summary = "Change the family view's settings, calendar selection or default calendar (owner and maintainers)")
	Configuration update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@RequestBody Views.Update body) {
		return this.views.updateFamily(householdId, user.id(), body);
	}

	@GetMapping("/events")
	@Operation(operationId = "listFamilyViewEvents",
			summary = "What the family view shows between two moments, repeating events expanded")
	List<Occurrence> events(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID householdId,
			@RequestParam Instant from, @RequestParam Instant to) {
		this.households.requireMember(householdId, user.id());
		return this.views.familyEvents(householdId, Level.WRITE, from, to);
	}

}
