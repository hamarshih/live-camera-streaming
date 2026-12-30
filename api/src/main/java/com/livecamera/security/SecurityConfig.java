package com.livecamera.security;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import com.livecamera.AppProperties;

import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;

@Configuration
class SecurityConfig {

	static final String LOGIN_PATH = "/api/login";

	/** Media server callbacks carry their own signed token; health and metrics use a private port. */
	@Bean
	@Order(1)
	SecurityFilterChain internal(HttpSecurity http) throws Exception {
		return http
			.securityMatchers(
					matchers -> matchers.requestMatchers(EndpointRequest.toAnyEndpoint())
						.requestMatchers("/internal/**"))
			.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.build();
	}

	@Bean
	@Order(2)
	SecurityFilterChain api(HttpSecurity http, Clock clock) throws Exception {
		LoginThrottle throttle = new LoginThrottle(LOGIN_PATH, clock);
		return http
			.authorizeHttpRequests(requests -> requests.requestMatchers(HttpMethod.GET, "/api/session")
				.permitAll()
				.requestMatchers(HttpMethod.GET, "/api/cameras")
				.authenticated()
				.requestMatchers(HttpMethod.POST, "/api/cameras/*/playback")
				.authenticated()
				.requestMatchers("/api/cameras/**")
				.hasRole("ADMIN")
				.anyRequest()
				.denyAll())
			.csrf(CsrfConfigurer::spa)
			.addFilterBefore(throttle, UsernamePasswordAuthenticationFilter.class)
			.formLogin(form -> form.loginProcessingUrl(LOGIN_PATH).successHandler((request, response, user) -> {
				throttle.succeeded(request);
				response.setStatus(HttpStatus.NO_CONTENT.value());
			}).failureHandler((request, response, ex) -> {
				throttle.failed(request);
				response.setStatus(HttpStatus.UNAUTHORIZED.value());
			}))
			.logout(logout -> logout.logoutUrl("/api/logout")
				.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
			.exceptionHandling(
					errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
			.requestCache(cache -> cache.disable())
			.headers(Customizer.withDefaults())
			.build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	@Bean
	UserDetailsService users(AppProperties properties, PasswordEncoder encoder) {
		AppProperties.Users settings = properties.users();
		List<UserDetails> users = new ArrayList<>();
		users.add(User.withUsername(settings.adminUsername())
			.password(encoder.encode(settings.adminPassword()))
			.roles("ADMIN")
			.build());
		if (settings.viewerPassword() != null && !settings.viewerPassword().isBlank()) {
			users.add(User.withUsername(settings.viewerUsername())
				.password(encoder.encode(settings.viewerPassword()))
				.roles("VIEWER")
				.build());
		}
		return new InMemoryUserDetailsManager(users);
	}

}
