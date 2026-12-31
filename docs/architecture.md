# Architecture

The application separates two jobs that have very different needs:

- **Control:** which cameras exist, who may see them, and whether each one is connected. This is small, important data. The Java service and PostgreSQL do this.
- **Media:** moving video. This is a lot of data that nobody has to store. MediaMTX does this.

Video never passes through Java. The Java service tells a media server which camera to pull, watches the result, and gives each browser a short-lived token to watch it.

## Overview

```mermaid
flowchart LR
  browser["Browser<br/>React"]
  subgraph stack["Docker Compose"]
    web["web<br/>Caddy"]
    api["api<br/>Java 21, Spring Boot"]
    media["media-1<br/>MediaMTX"]
    db[("db<br/>PostgreSQL")]
  end
  camera["Cameras<br/>RTSP, HLS"]

  browser -- "web page, API, HLS, WebRTC setup" --> web
  browser <-- "WebRTC video, port 8189" --> media
  web -- "/api" --> api
  web -- "/media" --> media
  api -- "add, remove, watch streams" --> media
  media -- "is this token valid?" --> api
  api --> db
  media -- "one connection per camera" --> camera
```

| Part | Responsibility | Holds state |
| --- | --- | --- |
| `web` | The only HTTP entry point. Serves the web client, routes requests, handles HTTPS, sets security headers. | No |
| `api` | Accounts, cameras, address checks, stream supervision, tokens, metrics. | No, everything is in the database |
| `media-N` | Pulls each camera once and sends it to any number of viewers without transcoding. | Only running streams, which the API restores |
| `db` | Cameras with their encrypted URLs, stream status, login sessions. | Yes |

## Watching a camera

```mermaid
sequenceDiagram
  participant B as Browser
  participant A as Java API
  participant M as MediaMTX
  participant C as Camera

  A->>M: Pull this camera
  M->>C: Connect with RTSP or HLS
  C-->>M: Video
  A->>M: Is video arriving?
  M-->>A: Yes
  Note over A: Status is LIVE
  B->>A: Open playback
  A-->>B: Addresses and a token for this camera
  B->>M: WebRTC offer with the token (WHEP)
  M->>A: Is this token valid?
  A-->>M: Yes, until it expires
  M-->>B: Video over WebRTC
  opt WebRTC does not work here
    B->>M: HLS playlist with the token
    M-->>B: Video over HTTP
  end
```

The browser tries WebRTC first. It switches to HLS if there is no connection within 5 seconds, no picture within 12 seconds, or the video breaks off at the start. It opens a new session one minute before its token expires and swaps it in once it shows a picture.

## Keeping a stream alive

Each camera has a wish (`running`, set by the user) and an observed status. A supervisor in the Java service compares them twice a second and takes one short step at a time. No step waits for a camera, so one that hangs cannot delay the others.

```mermaid
stateDiagram-v2
  [*] --> STOPPED
  STOPPED --> CONNECTING: start
  CONNECTING --> LIVE: video arrives
  CONNECTING --> RECONNECTING: error, or silent for 20 s
  LIVE --> RECONNECTING: error, or no new data for 20 s
  RECONNECTING --> CONNECTING: delay is over
  CONNECTING --> STOPPED: stop
  LIVE --> STOPPED: stop
  RECONNECTING --> STOPPED: stop
```

- The delay between attempts doubles from 2 to 60 seconds. Up to a fifth is taken off at random, so cameras that failed together do not all return at once.
- The delay starts from 2 seconds again after 30 seconds of stable video.
- The reason for a failure is translated into plain words, with addresses removed because they can contain a password.
- Separately, each browser reconnects when only its own connection breaks.

## Scaling out

`compose.scale.yml` runs two API copies and two media servers.

```mermaid
flowchart LR
  viewers["Viewers"] --> web["web"]
  web --> api1["api copy 1"]
  web --> api2["api copy 2"]
  web --> m1["media-1"]
  web --> m2["media-2"]
  api1 --> db[("PostgreSQL")]
  api2 --> db
  viewers <-- "WebRTC" --> m1
  viewers <-- "WebRTC" --> m2
  m1 --> a["Cameras 1, 4, 6"]
  m2 --> b["Cameras 2, 3, 5"]
```

- **API copies** need no leader. Each takes the cameras that are due with `FOR UPDATE SKIP LOCKED` and a 20-second lease. If a copy dies, its leases end and another copy continues. A version number stops a late write from undoing a user's stop.
- **Media servers** share the cameras by rendezvous hashing: a new server takes over only its own share. When a server fails, each of its cameras moves to the next one in its order.
- **Sessions** are in the database, so any copy can answer any request.
- **Cameras** receive one connection however many people watch.

Tested with eight cameras: stopping an API copy was not visible to viewers. After stopping a media server, all of its cameras were playing again from the other one within about 8 seconds.

To use several machines, run the same images under an orchestrator. Every media server needs the name `media-<number>` inside the network, and its WebRTC port must be reachable from the browsers. PostgreSQL then becomes the part to make highly available, for example with a managed service.

## Security

| Threat | Protection |
| --- | --- |
| A camera URL is used to reach internal systems (SSRF) | Private, loopback, link-local and reserved addresses are refused unless an administrator lists them. This is checked when a camera is added and again on every connection. The media servers are not on the database network. |
| Camera passwords leak | URLs are encrypted with AES-256-GCM and bound to their camera. The interface, the API and the logs only show the URL without its password and query values. |
| Someone watches without permission | Every media request needs a signed token that is valid for one camera, for watching only, for at most an hour. |
| Someone controls the media server | Its control API is not published, and it accepts only the Java service's own one-minute tokens. |
| Password guessing | Five wrong passwords block the address for a minute. |
| Forged requests from other sites | CSRF tokens, `SameSite=Strict` session cookies, no cross-origin access. |
| Script injection | A strict Content Security Policy, and no third-party scripts. |
| A compromised container | The web, API and media containers run read-only, without extra privileges, and with all capabilities dropped except the one that Caddy needs for ports 80 and 443. |

There are two roles. An administrator manages cameras. The optional viewer account can only watch.

## Decisions

**MediaMTX instead of handling video in Java.** RTSP, WebRTC and HLS need years of work to get right. MediaMTX is a small, open-source server that does exactly this and has a control API. Java keeps what is specific to this application. The `MediaServer` interface is the only place that knows about MediaMTX.

**WebRTC with an HLS fallback.** In a test on one machine with a synthetic camera, WebRTC was typically 40 ms behind and HLS 2.0 to 2.4 seconds. WebRTC cannot play every camera or cross every network, though: browsers do not decode H.264 with B-frames over WebRTC, and some firewalls block it. HLS covers those cases. Real networks add delay to both.

**No transcoding.** Video is passed on as the camera sends it. That keeps CPU use low and quality unchanged, but the browser has to support the camera's codec.

**Status in PostgreSQL, without a message queue or a cache.** The supervisor updates one small row per live camera about once a second. One database keeps the setup simple, and it is what makes API copies interchangeable. A queue would be worth adding if many more services needed these events.

**Polling the camera list every 2 seconds.** It is simple, it survives restarts, and it works through any proxy. Server-sent events would be the next step for many viewers.

**A duplicate camera needs a confirmation, but is not blocked.** Showing one camera twice is usually a mistake, but can be intended. The Java service compares the full address without the account. It decrypts the stored URLs for this, because equal URLs are encrypted differently. That is fast for the number of cameras one installation has.

**The proxy joins everything into one origin.** The browser sees one address, so no cross-origin rules are needed and cookies can be strict.

## Known limitations

- **Codecs:** H.264 is the safe choice. H.265 works only in browsers that support it.
- **Audio** is not played. Most cameras send AAC, which WebRTC does not support.
- **No recording.** Snapshots are saved by the browser and are not kept on the server.
- **WebRTC needs port 8189** over UDP or TCP. There is no TURN server, so viewers behind stricter firewalls get HLS.
- **DNS and redirects:** the address check happens just before the media server connects. A malicious host could still change its DNS record in between, and an HLS server could redirect to an internal address. If people you do not trust can add cameras, also block private ranges with a firewall on the media servers.
- **Duplicates** are recognised by their address. One camera that is reachable under two addresses, such as a name and an IP address, counts as two.
- **Accounts** come from environment variables. For more than a small team, connect an identity provider with OpenID Connect.
- **The password limit** is counted by each API copy separately.
- **`APP_SECRET` cannot be rotated** without entering the camera URLs again.
- **One PostgreSQL server** is included. If it is down, streams that are already open continue until their token expires, but nothing can be started or changed.
- **The example cameras** belong to the California Department of Transportation and can be refused or offline at any time.
