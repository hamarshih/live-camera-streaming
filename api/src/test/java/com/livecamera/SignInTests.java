package com.livecamera;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Over real HTTP, because the mock server does not apply the cookie settings. It needs a fresh
 * application, because csrf() in other tests replaces the token store of the one they share.
 */
@IntegrationTest
@DirtiesContext(classMode = ClassMode.BEFORE_CLASS)
class SignInTests {

	@LocalServerPort
	private int port;

	@Test
	void signInOpensASessionAndNeedsACsrfToken() throws Exception {
		CookieManager cookies = new CookieManager();
		try (HttpClient browser = HttpClient.newBuilder().cookieHandler(cookies).build()) {
			assertThat(browser.send(request("/api/session").build(), BodyHandlers.ofString()).body())
				.contains("\"canManage\":false");
			String csrf = cookies.getCookieStore()
				.getCookies()
				.stream()
				.filter(cookie -> cookie.getName().equals("XSRF-TOKEN"))
				.findFirst()
				.orElseThrow()
				.getValue();
			HttpRequest.Builder signIn = request("/api/login")
				.header("Content-Type", MediaType.APPLICATION_FORM_URLENCODED_VALUE)
				.POST(BodyPublishers.ofString("username=admin&password=admin-password"));

			assertThat(browser.send(signIn.build(), BodyHandlers.discarding()).statusCode()).isBetween(401, 403);
			HttpResponse<Void> signedIn = browser.send(signIn.header("X-XSRF-TOKEN", csrf).build(),
					BodyHandlers.discarding());
			assertThat(signedIn.statusCode()).isEqualTo(204);
			assertThat(signedIn.headers().allValues("Set-Cookie")).anySatisfy(cookie -> assertThat(cookie)
				.startsWith("LIVECAMERA_SESSION=")
				.containsIgnoringCase("HttpOnly")
				.containsIgnoringCase("SameSite=Strict"));
			assertThat(browser.send(request("/api/session").build(), BodyHandlers.ofString()).body())
				.contains("\"username\":\"admin\"", "\"canManage\":true");
		}
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
	}

}
