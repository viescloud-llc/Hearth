package com.viescloud.hearth.instance;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(requiredProperties = { "name", "version" })
record InstanceStatus(String name, String version) {
}
