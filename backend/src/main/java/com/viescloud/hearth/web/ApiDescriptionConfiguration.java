package com.viescloud.hearth.web;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.servers.Server;

import org.springframework.context.annotation.Configuration;

/**
 * Describes the API published at {@code /api/openapi}. The Angular client is generated from it.
 */
@Configuration(proxyBeanMethods = false)
@OpenAPIDefinition(info = @Info(title = "Hearth API", version = "1"), servers = @Server(url = "/"))
class ApiDescriptionConfiguration {

}
