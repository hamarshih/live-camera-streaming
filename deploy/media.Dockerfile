FROM alpine:3.23 AS certificates

# The official image has no certificate authorities, so it refuses every https:// camera.
FROM bluenviron/mediamtx:1.23.0
COPY --from=certificates /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/ca-certificates.crt
