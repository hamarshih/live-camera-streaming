package com.livecamera.source;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import com.livecamera.AppProperties;

import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

/**
 * Decides which camera URLs the server may connect to. Without this check, anyone who can
 * add a camera could make the server call internal systems (server-side request forgery).
 */
@Component
public class SourceUrlPolicy {

	private static final Map<String, String> PROTOCOLS = Map.of("rtsp", "RTSP", "rtsps", "RTSPS", "http", "HLS",
			"https", "HLS");

	private static final Map<String, Integer> DEFAULT_PORTS = Map.of("rtsp", 554, "rtsps", 322, "http", 80, "https",
			443);

	private static final int MAX_LENGTH = 2048;

	/** Ranges that are not public but that InetAddress has no method for. */
	private static final List<IpAddressMatcher> RESERVED = Stream
		.of("0.0.0.0/8", "100.64.0.0/10", "192.0.0.0/24", "192.0.2.0/24", "198.18.0.0/15", "198.51.100.0/24",
				"203.0.113.0/24", "240.0.0.0/4", "fc00::/7", "64:ff9b::/96", "64:ff9b:1::/48", "2001::/32", "2002::/16",
				"100::/64")
		.map(IpAddressMatcher::new)
		.toList();

	private final Set<String> allowedHosts;

	private final List<IpAddressMatcher> allowedRanges;

	public SourceUrlPolicy(AppProperties properties) {
		List<String> entries = properties.privateAllowlist()
			.stream()
			.map(entry -> entry.strip().toLowerCase(Locale.ROOT))
			.filter(entry -> !entry.isEmpty())
			.toList();
		this.allowedRanges = entries.stream().filter(SourceUrlPolicy::isAddress).map(IpAddressMatcher::new).toList();
		this.allowedHosts = Set.copyOf(entries.stream().filter(entry -> !isAddress(entry)).toList());
	}

	private static boolean isAddress(String entry) {
		return entry.contains(":") || entry.contains("/") || entry.matches("[0-9.]+");
	}

	/** Checks the URL and returns it in normalised form. */
	public URI check(String url) {
		URI uri = parse(url);
		String host = uri.getHost().toLowerCase(Locale.ROOT);
		if (allowedHosts.contains(host)) {
			return uri;
		}
		for (InetAddress address : resolve(host)) {
			if (!isPublic(address) && allowedRanges.stream().noneMatch(range -> range.matches(address.getHostAddress()))) {
				throw new InvalidSourceException(
						"This address is on a private network. An administrator must add it to CAMERA_PRIVATE_ALLOWLIST first.");
			}
		}
		return uri;
	}

	public static String protocol(URI uri) {
		return PROTOCOLS.get(uri.getScheme().toLowerCase(Locale.ROOT));
	}

	/** The URL without credentials or query values, safe to show and to log. */
	public static String display(URI uri) {
		String port = uri.getPort() == -1 ? "" : ":" + uri.getPort();
		String path = uri.getRawPath() == null ? "" : uri.getRawPath();
		return uri.getScheme() + "://" + uri.getHost() + port + path + (uri.getRawQuery() == null ? "" : "?...");
	}

	/** Whether both URLs open the same stream, no matter which account they sign in with. */
	public static boolean sameStream(URI one, URI other) {
		return address(one).equals(address(other));
	}

	private static String address(URI uri) {
		String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
		int port = uri.getPort() == -1 ? DEFAULT_PORTS.get(scheme) : uri.getPort();
		String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
		return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + ":" + port + path
				+ (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
	}

	private static URI parse(String url) {
		if (url == null || url.isBlank()) {
			throw new InvalidSourceException("Enter the stream URL.");
		}
		if (url.length() > MAX_LENGTH) {
			throw new InvalidSourceException("The stream URL is too long.");
		}
		URI uri;
		try {
			uri = new URI(url.strip()).parseServerAuthority();
		}
		catch (URISyntaxException ex) {
			throw new InvalidSourceException(
					"This is not a valid URL. Special characters in a password must be percent-encoded, for example @ as %40.");
		}
		if (uri.getScheme() == null || !PROTOCOLS.containsKey(uri.getScheme().toLowerCase(Locale.ROOT))) {
			throw new InvalidSourceException("The URL must start with rtsp://, rtsps://, http:// or https://.");
		}
		if (uri.getHost() == null) {
			throw new InvalidSourceException("The URL has no host name.");
		}
		if (uri.getRawFragment() != null) {
			throw new InvalidSourceException("The URL must not contain a # part.");
		}
		return uri;
	}

	private static InetAddress[] resolve(String host) {
		try {
			return InetAddress.getAllByName(host);
		}
		catch (UnknownHostException ex) {
			throw new InvalidSourceException("The host name could not be found.");
		}
	}

	private static boolean isPublic(InetAddress address) {
		return !(address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
				|| address.isSiteLocalAddress() || address.isMulticastAddress()
				|| RESERVED.stream().anyMatch(range -> range.matches(address.getHostAddress())));
	}

}
