package com.viescloud.hearth;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class HearthApplicationTests {

	/** The committed API description the Angular client is generated from. */
	private static final Path COMMITTED_API = Path.of("..", "api", "openapi.json");

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	private final HttpClient http = HttpClient.newHttpClient();

	@Test
	void migrationsHaveRun() {
		Integer applied = this.jdbc.queryForObject("select count(*) from flyway_schema_history where success",
				Integer.class);
		assertThat(applied).isPositive();
	}

	@Test
	void statusIsPublic() throws Exception {
		HttpResponse<String> response = get("/api/status");
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).contains("\"name\":\"Hearth\"");
	}

	@Test
	void healthIsUp() throws Exception {
		HttpResponse<String> response = get("/actuator/health");
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).contains("\"status\":\"UP\"");
	}

	@Test
	void deepLinksReturnTheEntryPage() throws Exception {
		for (String path : new String[] { "/", "/household/42/settings", "/k/some-kiosk-token" }) {
			HttpResponse<String> response = get(path);
			assertThat(response.statusCode()).as(path).isEqualTo(200);
			assertThat(response.body()).as(path).contains("Hearth test entry page");
		}
	}

	@Test
	void plainPagesAreServedWithoutTheirExtension() throws Exception {
		for (String path : new String[] { "/about", "/about.html" }) {
			HttpResponse<String> response = get(path);
			assertThat(response.statusCode()).as(path).isEqualTo(200);
			assertThat(response.body()).as(path).contains("Plain test page").doesNotContain("Hearth test entry page");
			assertThat(response.headers().firstValue("Content-Type")).as(path).hasValueSatisfying(
					type -> assertThat(type).startsWith("text/html"));
		}
	}

	@Test
	void realFilesAreServed() throws Exception {
		assertThat(get("/styles.css").body()).isEqualTo("body{}\n");
	}

	@Test
	void missingFilesAndUnknownBackendPathsNeverReturnTheEntryPage() throws Exception {
		assertThat(get("/missing.js").statusCode()).isEqualTo(404);
		// Unknown backend paths are indistinguishable from protected ones until signed in.
		for (String path : new String[] { "/api/no-such-thing", "/api", "/actuator/no-such-thing" }) {
			HttpResponse<String> response = get(path);
			assertThat(response.statusCode()).as(path).isEqualTo(401);
			assertThat(response.body()).as(path).doesNotContain("Hearth test entry page");
		}
	}

	/**
	 * Keeps {@code api/openapi.json} in step with the code. Run with
	 * {@code -Dhearth.openapi.update=true} to rewrite the file after an intended API change.
	 */
	@Test
	void committedApiDescriptionIsCurrent() throws Exception {
		String published = get("/api/openapi").body().strip() + "\n";
		if (Boolean.getBoolean("hearth.openapi.update")) {
			Files.createDirectories(COMMITTED_API.getParent());
			Files.writeString(COMMITTED_API, published);
		}
		assertThat(COMMITTED_API).as("run ./mvnw test -Dhearth.openapi.update=true to refresh it")
			.exists()
			.hasContent(published);
	}

	private HttpResponse<String> get(String path) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path)).build();
		return this.http.send(request, HttpResponse.BodyHandlers.ofString());
	}

}
