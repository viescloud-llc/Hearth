package com.viescloud.hearth.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import jakarta.servlet.http.HttpServletRequest;

import com.viescloud.hearth.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The test client connects from the loopback address, so whether its forwarded headers are believed
 * depends only on whether loopback matches the trusted proxy pattern.
 */
final class ForwardedHeadersTests {

	private ForwardedHeadersTests() {
	}

	@TestComponent
	@RestController
	static class EchoController {

		@GetMapping("/api/test/echo-url")
		String echo(HttpServletRequest request) {
			return request.getRequestURL() + " from " + request.getRemoteAddr();
		}

	}

	static String echoWithForwardedHeaders(int port) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/test/echo-url"))
			.header("X-Forwarded-Proto", "https")
			.header("X-Forwarded-Host", "hearth.example.org")
			.header("X-Forwarded-Port", "443")
			.header("X-Forwarded-For", "203.0.113.7")
			.build();
		HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).isEqualTo(200);
		return response.body();
	}

}

@Import({ TestcontainersConfiguration.class, ForwardedHeadersTests.EchoController.class })
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ForwardedHeadersFromTrustedProxyTests {

	@LocalServerPort
	int port;

	@Test
	void forwardedHeadersAreApplied() throws Exception {
		assertThat(ForwardedHeadersTests.echoWithForwardedHeaders(this.port))
			.isEqualTo("https://hearth.example.org/api/test/echo-url from 203.0.113.7");
	}

}

@Import({ TestcontainersConfiguration.class, ForwardedHeadersTests.EchoController.class })
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
	properties = "server.tomcat.remoteip.internal-proxies=10\\.99\\.99\\.99")
class ForwardedHeadersFromUntrustedClientTests {

	@LocalServerPort
	int port;

	@Test
	void forwardedHeadersAreIgnored() throws Exception {
		assertThat(ForwardedHeadersTests.echoWithForwardedHeaders(this.port))
			.startsWith("http://localhost:" + this.port + "/api/test/echo-url")
			.doesNotContain("203.0.113.7");
	}

}
