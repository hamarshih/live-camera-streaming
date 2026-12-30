package com.livecamera;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.testcontainers.postgresql.PostgreSQLContainer;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/** The whole application with a real database. The background jobs are too slow to interfere. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = { "management.server.port=0", "app.secret=" + TestProperties.SECRET, "app.users.admin-password=admin-password",
		"app.users.viewer-password=viewer-password", "app.max-cameras=5", "app.supervisor.tick=1h",
		"app.supervisor.cleanup=1h" })
@AutoConfigureMockMvc
@Import(IntegrationTest.Services.class)
public @interface IntegrationTest {

	@TestConfiguration(proxyBeanMethods = false)
	class Services {

		@Bean
		@ServiceConnection
		PostgreSQLContainer database() {
			return new PostgreSQLContainer("postgres:18-alpine");
		}

		@Bean
		@Primary
		FakeMediaServer fakeMediaServer() {
			return new FakeMediaServer();
		}

	}

}
