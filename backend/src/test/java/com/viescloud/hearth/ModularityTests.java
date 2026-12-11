package com.viescloud.hearth;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

import static org.assertj.core.api.Assertions.assertThat;

class ModularityTests {

	private final ApplicationModules modules = ApplicationModules.of(HearthApplication.class);

	@Test
	void modulesOnlyUseEachOthersPublicInterfaces() {
		this.modules.verify();
	}

	@Test
	void specifiedModulesExist() {
		assertThat(this.modules.stream().map(module -> module.getIdentifier().toString()))
			.contains("instance", "identity", "household", "connection", "calendar", "view", "kiosk");
	}

}
