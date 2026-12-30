package com.livecamera.media;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.livecamera.AppProperties;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/** Talks to the control API of MediaMTX. */
@Component
class MediaMtxServer implements MediaServer {

	private static final int PAGE_SIZE = 1000;

	private final RestClient http;

	private final String apiUrlTemplate;

	MediaMtxServer(RestClient.Builder builder, AppProperties properties, MediaTokens tokens) {
		JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).build());
		requests.setReadTimeout(Duration.ofSeconds(3));
		this.http = builder.requestFactory(requests)
			.requestInterceptor((request, body, execution) -> {
				request.getHeaders().setBearerAuth(tokens.forControlApi());
				return execution.execute(request, body);
			})
			.build();
		this.apiUrlTemplate = properties.media().apiUrlTemplate();
	}

	@Override
	public void add(String node, String path, String sourceUrl) {
		remove(node, path);
		http.post()
			.uri(url(node, "/v3/config/paths/add/{path}"), path)
			.body(Map.of("source", sourceUrl, "sourceOnDemand", false, "rtspTransport", "tcp"))
			.retrieve()
			.toBodilessEntity();
	}

	@Override
	public void remove(String node, String path) {
		http.delete()
			.uri(url(node, "/v3/config/paths/delete/{path}"), path)
			.retrieve()
			.onStatus(MediaMtxServer::isNotFound, (request, response) -> {
			})
			.toBodilessEntity();
	}

	@Override
	public Optional<Status> status(String node, String path) {
		try {
			PathInfo info = http.get()
				.uri(url(node, "/v3/paths/get/{path}"), path)
				.retrieve()
				.requiredBody(PathInfo.class);
			SourceInfo source = http.get()
				.uri(url(node, "/v3/paths/static-sources/get/{path}"), path)
				.retrieve()
				.requiredBody(SourceInfo.class);
			Track video = info.tracks2() == null ? null
					: info.tracks2()
						.stream()
						.filter(track -> track.codecProps() != null && track.codecProps().width() != null)
						.findFirst()
						.orElse(null);
			String error = source.lastError() == null || source.lastError().isBlank() ? null : source.lastError();
			return Optional.of(new Status(info.available(), info.inboundBytes(), info.readerCount(),
					video == null ? null : video.codec(), video == null ? null : video.codecProps().width(),
					video == null ? null : video.codecProps().height(), error));
		}
		catch (HttpClientErrorException.NotFound ex) {
			return Optional.empty();
		}
	}

	@Override
	public Set<String> configuredPaths(String node) {
		return http.get()
			.uri(url(node, "/v3/config/paths/list?itemsPerPage={size}"), PAGE_SIZE)
			.retrieve()
			.requiredBody(PathList.class)
			.items()
			.stream()
			.map(PathName::name)
			.collect(Collectors.toSet());
	}

	private String url(String node, String path) {
		return apiUrlTemplate.replace("{node}", node) + path;
	}

	private static boolean isNotFound(HttpStatusCode status) {
		return status.value() == 404;
	}

	record PathInfo(boolean available, long inboundBytes, int readerCount, List<Track> tracks2) {
	}

	record Track(String codec, CodecProps codecProps) {
	}

	record CodecProps(Integer width, Integer height) {
	}

	record SourceInfo(String lastError) {
	}

	record PathList(List<PathName> items) {
	}

	record PathName(String name) {
	}

}
