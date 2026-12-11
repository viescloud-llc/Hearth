package com.viescloud.hearth.instance;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/status")
@Tag(name = "status")
class StatusController {

	private final String version;

	StatusController(ObjectProvider<BuildProperties> buildProperties) {
		BuildProperties build = buildProperties.getIfAvailable();
		this.version = (build != null) ? build.getVersion() : "dev";
	}

	@GetMapping
	@Operation(operationId = "getStatus", summary = "Basic facts about this instance, readable without signing in")
	InstanceStatus getStatus() {
		return new InstanceStatus("Hearth", this.version);
	}

}
