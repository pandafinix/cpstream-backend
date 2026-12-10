# CPStream Backend

CPStream Backend is the Spring Boot API server for CPStream, a competitive-programming focused livestreaming platform where users can stream problem-solving sessions, manage stream metadata, chat with viewers, and discover live programming streams.

This backend handles stream management, LiveKit ingress creation (self-hosted or LiveKit Cloud), LiveKit token generation, webhook-based live status updates (with signature verification), PostgreSQL persistence, Redis-backed chat rate limiting, chat APIs, thumbnail uploads, follow/block features, and profile-aware chat for signed-in and anonymous viewers.

> **Deploying?** Read [deploy/README.md](deploy/README.md) — it covers a local
> full-stack docker-compose run and a public Kubernetes deployment with
> self-hosted LiveKit (k3s on a cheap VPS or managed DOKS/GKE/AKS).

---

## Features

* Spring Boot REST API
* PostgreSQL persistence with Spring Data JPA
* Redis-backed chat rate limiting
* LiveKit RTMP ingress generation
* LiveKit viewer token generation
* LiveKit webhook signature + sha256 checksum verification (production-safe public endpoint)
* Self-hosted LiveKit support (server + RTMP ingress) via docker-compose and Kubernetes manifests in `deploy/`
* Stream thumbnail uploads (PNG/JPEG/WebP/GIF, ≤ 2 MB) served from `/uploads/**`
* Chat identity: signed-in users chat with their id and a link to their profile; anonymous viewers get random `anon-*` ids
* Stream metadata management
* Public live stream listing
* Stream search by title, platform, language, and difficulty
* Chat message APIs
* Chat settings support (all enforced server-side):
* enable/disable chat — disabled stream rejects messages with 403
* delayed chat — readers only see messages older than ~15 seconds
* followers-only chat — only registered followers of the streamer can post
* Follow system
* Block system
* User synchronization APIs
* Public stream responses protected from exposing sensitive stream keys
* Actuator health endpoints (`/actuator/health`, liveness/readiness probes for Kubernetes)
* Consistent JSON error responses via a global exception handler

---

## Tech Stack

* Java
* Spring Boot
* Spring Data JPA
* PostgreSQL
* Redis
* LiveKit Server SDK
* Maven

---

## Repository Structure

```txt
src/
  main/
    java/com/cpstream/backend/
      block/        Block feature
      chat/         Chat APIs and chat rate-limit flow
      config/       Backend configuration
      follow/       Follow system
      health/       Health check endpoints
      livekit/      LiveKit token, ingress, and webhook logic
      stream/       Stream metadata and live stream APIs
      user/         User sync and user APIs
      BackendApplication.java

    resources/
      application-example.properties
      application.properties   # local only, ignored by Git

  test/
    java/com/cpstream/backend/
      BackendApplicationTests.java

pom.xml
mvnw
mvnw.cmd
```

---

## System Architecture

```txt
OBS
 ↓ RTMP
LiveKit Ingress
 ↓
LiveKit Room
 ↓ webhook
Spring Boot Backend
 ↓
PostgreSQL / Redis
 ↓
Next.js Frontend
```

---

## Live Streaming Flow

1. Streamer requests a new streaming connection from the frontend dashboard.
2. Backend creates a LiveKit RTMP ingress.
3. Backend stores the generated ingress details for the streamer.
4. Streamer copies the generated `serverUrl` and `streamKey` into OBS.
5. OBS streams to LiveKit.
6. LiveKit sends webhook events to the backend.
7. Backend updates the stream live status.
8. Frontend fetches the updated stream state and displays the stream as live.

---

## Prerequisites

* Java 17+
* Maven
* PostgreSQL
* Redis
* LiveKit project
* CPStream frontend running separately

---

## Configuration

Create the local config file:

```txt
src/main/resources/application.properties
```

Use this file as reference:

```txt
src/main/resources/application-example.properties
```

Example configuration:

```properties
spring.application.name=backend
spring.datasource.url=${DATABASE_URL:jdbc:postgresql://localhost:5432/cpstream}
spring.datasource.username=${DATABASE_USERNAME:YOUR_DB_USERNAME}
spring.datasource.password=${DATABASE_PASSWORD:YOUR_DB_PASSWORD}

# self-hosted LiveKit example (ws:// + no TLS locally).
# Use wss://livekit.your-domain.com in production.
livekit.ws-url=${LIVEKIT_WS_URL:ws://localhost:7880}
livekit.api-key=${LIVEKIT_API_KEY:YOUR_LIVEKIT_API_KEY}
livekit.api-secret=${LIVEKIT_API_SECRET:YOUR_LIVEKIT_API_SECRET}
livekit.webhook-verify=true

spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}
```

See `src/main/resources/application-example.properties` for the full list
(actuator health probes, upload directory, multipart limits, Clerk JWT, CORS).

Do not commit real credentials. `application.properties` is ignored by Git.

---

## Local Setup

### 1. Start PostgreSQL

Create a PostgreSQL database:

```txt
cpstream
```

Update your database username and password in:

```txt
src/main/resources/application.properties
```

### 2. Start Redis

Using Docker:

```bash
docker run --name cpstream-redis -p 6379:6379 -d redis:7-alpine
```

If the Redis container already exists:

```bash
docker start cpstream-redis
```

### 3. Run the backend

Using Maven:

```bash
mvn spring-boot:run
```

Or using Maven wrapper:

```bash
./mvnw spring-boot:run
```

On Windows PowerShell:

```powershell
.\mvnw spring-boot:run
```

Default backend URL:

```txt
http://localhost:8080
```

---

## Main API Areas

### Streams

```txt
GET    /api/streams
GET    /api/streams/live
GET    /api/streams/search?term=...
GET    /api/streams/user/{username}
PATCH  /api/streams/{streamId}
```

### LiveKit

```txt
POST   /api/livekit/token
POST   /api/livekit/ingress
POST   /api/livekit/webhook    # public, verified via LiveKit JWT + sha256 signature
DELETE /api/livekit/ingress/{ingressId}
```

### Thumbnails & uploads

```txt
POST   /api/streams/{streamId}/thumbnail   # AUTH (owner) - multipart/form-data, field "file"
GET    /uploads/{file}                      # public, serves stored thumbnails
```

### Chat

```txt
POST   /api/chat/messages
GET    /api/chat/messages/{roomName}
POST   /api/chat/anonymous-identity   # random id for signed-out viewers
```

Chat messages include the sender's short id (`senderShortId`), profile link
(`senderProfileUrl`, only for registered users) and an `anonymous` flag.
Redis is used to rate-limit repeated messages.

### Users, Follow, and Block

```txt
User sync APIs
Follow APIs
Block APIs
```

---

## Security Notes

Public stream APIs must not expose sensitive streaming credentials such as:

```txt
streamKey
serverUrl
ingressId
```

These values should only be available to the authenticated streamer through dashboard-specific flows.

The public stream response should only expose safe metadata such as:

* stream title
* thumbnail
* username
* live status
* platform
* difficulty
* language
* chat settings

---

## Frontend Integration

This backend is intended to work with the CPStream frontend repository.

The frontend should point to the backend using:

```env
NEXT_PUBLIC_BACKEND_URL=http://localhost:8080
```

For production, replace it with the deployed backend URL.

---

## LiveKit Webhook Setup

The webhook endpoint verifies the signature and sha256 body checksum of every
request exactly the way the official LiveKit server SDKs do. Unsigned
requests get `401`.

For local testing with ngrok:

```bash
ngrok http 8080
```

Use the generated HTTPS URL in the LiveKit dashboard webhook settings:

```txt
https://your-ngrok-url.ngrok-free.app/api/livekit/webhook
```

For production, configure LiveKit webhook to point to the deployed backend:

```txt
https://your-backend-domain.com/api/livekit/webhook
```

---

## Deployment Notes

Full instructions live in **[deploy/README.md](deploy/README.md)**. Summary:

1. Run the whole stack locally with `docker compose` (Postgres, Redis, self-hosted LiveKit + ingress, backend) and rehearse the demo.
2. For public use: k3s on a small VPS (cheapest real Kubernetes) or managed DOKS/GKE/AKS; ingress-nginx + cert-manager for TLS; a domain (or `sslip.io`) pointing at the node.
3. The backend image is built from the repo's `Dockerfile`; uploads are stored on a PVC mounted at `UPLOAD_DIR` (default `/data/uploads`).
4. LiveKit self-hosting: `livekit-server` + `livekit/ingress` (RTMP) run alongside the backend; `LIVEKIT_KEYS` injects the key pair; webhooks point at the public backend URL and are signature-verified (`LIVEKIT_WEBHOOK_VERIFY=true`).
5. Set `NEXT_PUBLIC_BACKEND_URL` and `NEXT_PUBLIC_LIVEKIT_WS_URL` in the frontend environment; add the production frontend origin to `FRONTEND_URL` and to Clerk's allowed origins.

Required production environment variables: see the reference table in
[deploy/README.md](deploy/README.md#env-var-reference-backend).

---

## Current Status

* LiveKit streaming tested successfully
* OBS RTMP ingress tested successfully
* LiveKit webhook tested successfully
* Live badge updates tested successfully
* Chat tested successfully
* Redis chat rate limiting tested successfully
* Public stream key exposure fixed
* Secret configuration protected from Git commits
* Chat sender id display + profile links (anonymous viewers get random ids)
* Stream thumbnail upload + static serving (`POST /api/streams/{id}/thumbnail`, `/uploads/**`)
* Webhook signature verification enforced by default
* Kubernetes deployment manifests + self-hosted LiveKit (see `deploy/`)
* Actuator health probes for K8s readiness/liveness
* Global JSON error handler (no more container error pages)

## Repository Structure (deployment assets)

```txt
Dockerfile                 # backend image (multi-stage, non-root)
.dockerignore
deploy/
  docker-compose.yml       # local full stack for demo rehearsal
  README.md                # deployment runbook (k3s/VPS + managed K8s)
  livekit/livekit.yaml     # dev LiveKit config
  k8s/                     # namespace, config, secrets template,
                           # postgres, redis, livekit server+ingress,
                           # backend (PVC uploads, probes), nginx ingress + TLS
docs/
  API_CONTRACT.md          # backend <-> frontend HTTP contract
  FRONTEND_AGENT_BRIEF.md  # paste-ready brief for the frontend agent
  BACKEND_AGENT_BRIEF.md   # paste-ready brief for the backend agent
```
