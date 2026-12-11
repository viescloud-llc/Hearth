package com.viescloud.hearth.web;

import java.io.IOException;
import java.util.List;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Serves the bundled Angular application. A path that is not a real file and does not belong to the
 * backend returns the entry page, so deep links and the kiosk link survive a reload.
 */
@Configuration(proxyBeanMethods = false)
class FrontendConfiguration implements WebMvcConfigurer {

	private static final String STATIC_LOCATION = "classpath:/static/";

	/** Path prefixes owned by the backend; a miss under these is a real 404. */
	private static final List<String> BACKEND_PREFIXES = List.of("api/", "actuator/");

	@Override
	public void addResourceHandlers(ResourceHandlerRegistry registry) {
		registry.addResourceHandler("/**")
			.addResourceLocations(STATIC_LOCATION)
			.resourceChain(true)
			.addResolver(new EntryPageFallbackResolver());
	}

	static final class EntryPageFallbackResolver extends PathResourceResolver {

		private final Resource entryPage = new ClassPathResource("static/index.html");

		@Override
		protected Resource getResource(String resourcePath, Resource location) throws IOException {
			Resource requested = super.getResource(resourcePath, location);
			if (requested != null) {
				return requested;
			}
			if (!isFrontendRoute(resourcePath)) {
				return null;
			}
			// Plain pages such as /about and /privacy are files; they must be readable without scripts.
			Resource page = resourcePath.isEmpty() ? null : super.getResource(resourcePath + ".html", location);
			if (page != null) {
				return page;
			}
			return this.entryPage.isReadable() ? this.entryPage : null;
		}

		static boolean isFrontendRoute(String path) {
			if (path.equals("api") || path.equals("actuator")
					|| BACKEND_PREFIXES.stream().anyMatch(path::startsWith)) {
				return false;
			}
			// A missing file (anything with an extension) stays a 404 instead of returning HTML.
			String lastSegment = path.substring(path.lastIndexOf('/') + 1);
			return !lastSegment.contains(".");
		}

	}

}
