# Live Camera Streaming

Watch RTSP and HLS cameras live in the browser. Add a camera by its URL and it plays with low latency over WebRTC, or over HLS where WebRTC is not possible. Lost connections are restored automatically.

![Two public traffic cameras and a local test camera with their statistics](docs/screenshot.png)

[Watch the demonstration](docs/demo.mp4) (90 seconds)

- Add, start, stop and remove any number of cameras, and watch them side by side
- Be asked first when a camera was already added
- See the status of each camera, the reason for a failure and the time until the next attempt
- Save snapshots, watch in full screen, and check bitrate, frame rate, packet loss and delay
- Sign in as an administrator, or as a viewer who can only watch

The backend is Java 21 with Spring Boot. [docs/architecture.md](docs/architecture.md) has the diagrams, the technical decisions and the known limitations.

## Run it

You need Docker with Compose 2.24.4 or newer.

```sh
./setup.sh
docker compose up -d --build --wait
```

`setup.sh` creates `.env` with random secrets and prints the administrator password. Open <http://localhost:8090> and sign in as `admin`.

**Add camera** offers public traffic cameras to try. To use a local test camera that needs no internet connection, start the demo profile and add `rtsp://demo-camera:8554/test`:

```sh
docker compose --profile demo up -d --build --wait
```

To see automatic reconnection, run `docker compose --profile demo stop demo-camera`, wait a few seconds, and run the same command with `start`.

`docker compose down` stops everything. Adding `-v` also deletes the cameras.

## Settings

All settings are in `.env`. Run `docker compose up -d` after a change.

| Setting | Meaning |
| --- | --- |
| `CAMERA_PRIVATE_ALLOWLIST` | Cameras on your own network that may be added, for example `192.168.1.0/24`. All other private addresses are refused. |
| `VIEWER_PASSWORD` | Creates the account `viewer`, which can only watch. |
| `CAMERA_LIMIT` | Highest number of cameras. |
| `BIND_ADDRESS`, `PUBLIC_HOST` | Set these to open the application to other computers. |
| `SITE_ADDRESS` | Your domain name. Turns on HTTPS with an automatic certificate. |

### On a server

Point a domain name at the server, open the ports 80 and 443 (TCP) and 8189 (UDP and TCP), and set:

```sh
SITE_ADDRESS=cameras.example.com
PUBLIC_HOST=cameras.example.com
BIND_ADDRESS=0.0.0.0
HTTP_PORT=80
HTTPS_PORT=443
```

Do not open the application to a network without HTTPS, because the password would be sent unencrypted.

### More capacity

```sh
docker compose -f compose.yml -f compose.scale.yml up -d --build --wait
```

This runs two copies of the API and two media servers. The second media server uses port 8190.

## Develop

You also need Java 21 and Node.js 24. The backend tests start PostgreSQL and MediaMTX in Docker.

```sh
cd api && ./mvnw verify               # backend tests
cd web && npm ci && npm run dev       # web client with live reload, uses the running stack
cd web && npm run lint && npm run build
cd web && npm run e2e                 # browser test, needs Google Chrome and the demo profile
```

| Folder | Content |
| --- | --- |
| `api` | Java service |
| `web` | React client and its proxy image |
| `deploy` | Configuration of Caddy, MediaMTX and the test camera |
| `docs` | Architecture and demonstration |

Metrics for Prometheus are at `http://api:9090/actuator/prometheus` inside the container network.
