package com.livecamera;

import java.time.Duration;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param secret master secret; encryption and token keys are derived from it
 * @param privateAllowlist hostnames, addresses or CIDR ranges that may be used as camera
 * sources even though they are not on the public internet
 */
@Validated
@ConfigurationProperties("app")
public record AppProperties(@NotBlank @Size(min = 32, message = "must be at least 32 characters") String secret,
		@Min(1) @DefaultValue("50") int maxCameras, @DefaultValue List<String> privateAllowlist,
		@NotNull @Valid Users users, @NotNull @Valid Media media, @NotNull @Valid @DefaultValue Supervisor supervisor) {

	/** The viewer account is optional and exists only when its password is set. */
	public record Users(@DefaultValue("admin") String adminUsername,
			@NotBlank @Size(min = 12, message = "must be at least 12 characters") String adminPassword,
			@DefaultValue("viewer") String viewerUsername, String viewerPassword) {

		@Override
		public String toString() {
			return "Users[adminUsername=" + adminUsername + ", viewerUsername=" + viewerUsername + "]";
		}

	}

	/**
	 * @param nodes names of the media servers that share the cameras
	 * @param apiUrlTemplate control API address of a node, with {node} as placeholder
	 */
	public record Media(@NotEmpty List<String> nodes, @NotBlank String apiUrlTemplate,
			@DefaultValue("1h") Duration viewerTokenTtl) {
	}

	/**
	 * @param connectTimeout how long a camera may take to deliver its first video
	 * @param stallTimeout how long a live camera may send nothing before it is reconnected
	 * @param stableAfter how long a camera must stay live before its retry delay is reset
	 */
	public record Supervisor(@DefaultValue("20s") Duration connectTimeout, @DefaultValue("20s") Duration stallTimeout,
			@DefaultValue("30s") Duration stableAfter, @DefaultValue("2s") Duration initialBackoff,
			@DefaultValue("60s") Duration maxBackoff, @Min(1) @DefaultValue("50") int batchSize) {
	}

	@Override
	public String toString() {
		return "AppProperties[maxCameras=" + maxCameras + ", users=" + users + ", media=" + media + "]";
	}

}
