package com.livecamera.security;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SessionController {

	/** Tells the web client who is signed in. Both values are null and false for a visitor. */
	@GetMapping("/api/session")
	SessionView session(Authentication user) {
		return user == null ? new SessionView(null, false)
				: new SessionView(user.getName(),
						user.getAuthorities().stream().anyMatch(role -> "ROLE_ADMIN".equals(role.getAuthority())));
	}

	record SessionView(String username, boolean canManage) {
	}

}
