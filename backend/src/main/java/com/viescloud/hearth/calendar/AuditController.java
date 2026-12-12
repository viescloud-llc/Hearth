package com.viescloud.hearth.calendar;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.viescloud.hearth.identity.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/audit")
@Tag(name = "audit")
class AuditController {

	private final AuditLog audit;

	AuditController(AuditLog audit) {
		this.audit = audit;
	}

	@GetMapping
	@Operation(operationId = "listAuditEntries",
			summary = "Recent changes made by others to calendars the user manages, and on kiosks of households they manage")
	List<AuditLog.Entry> list(@AuthenticationPrincipal AuthenticatedUser user) {
		return this.audit.visibleTo(user.id());
	}

}
