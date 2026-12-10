# BACKEND AGENT — paste this into the backend chat

Most backend work for the redeploy was done directly in the repo (by the lead
/ Arena agent). Your job is to **verify, harden, and fill gaps** — do not
rewrite what exists, and do not touch the frontend repo.

Read first: `README.md`, `docs/API_CONTRACT.md`, `deploy/README.md`,
`deploy/k8s/*.yaml`, and this file.

## Hard constraints

1. Never weaken security to make something "work":
   - `LIVEKIT_WEBHOOK_VERIFY` stays `true` outside of local debugging.
   - Public APIs must not leak `streamKey` / `serverUrl` / `ingressId`.
   - `/uploads/**` serves files only from the upload directory.
2. Keep `ddl-auto=update` — the DB migrates automatically. New `chat_messages`
   columns (`senderUserId`, `anonymous`) are nullable/defaulted so old rows survive.
   Existing messages will show as anonymous in the UI. That is expected.
3. Java 17, Spring Boot 3.5.x. Do not upgrade majors right before the redeploy.

## Verification tasks (in order)

1. **Build**: `./mvnw -B -DskipTests package` — fix anything that does not compile.
   The lead agent could not run a build in its sandbox; treat the new code as
   unverified until this passes. Pay special attention to:
   - `LiveKitWebhookVerifier` (jjwt 0.12 API: `Jwts.parser().verifyWith(...).requireIssuer(...)`),
   - `GlobalExceptionHandler` (`spring-boot-starter-actuator` was added to pom.xml),
   - `ThumbnailService`, `UploadWebConfig`, and the `/api/streams/{streamId}/thumbnail` endpoint,
   - `ChatService` (userRepository injected, `mapToResponses` bulk loader).
2. **Test**: `./mvnw test` — the `contextLoads` test needs a working datasource.
   Provide a scratch PostgreSQL (or H2 test profile **without** committing an H2
   dependency if it's not already there — prefer `docker run postgres:16-alpine`)
   or make the test meaningful for the new chat mapping logic instead.
3. **Endpoints smoke test** (with compose stack up, `deploy/docker-compose.yml`):
   - `POST /api/chat/anonymous-identity` → 200, `anon-*` shape (repeat 100x, no dupes expected)
   - `POST /api/chat/messages` anonymous → `anonymous: true`, `senderProfileUrl` null
   - same as a synced Clerk user → `anonymous: false`, `senderUsername` set
   - rate limit: 6 messages in 10s → 6th is 429
   - chat settings enforcement: PATCH isChatEnabled=false on your stream →
     posting returns **403**; isChatFollowersOnly=true → anonymous sender gets
     **403**, non-follower registered user gets **403**, follower gets **200**;
     with isChatDelayed=true, a freshly posted message does NOT appear in
     GET /api/chat/messages/{room} but does after ~15 seconds
   - unknown room: POST and GET return **404**
   - thumbnail upload: 3 MB file → 413; `.txt` → 415; valid png → 200 and
     `GET /uploads/<file>` returns the image with a 1h cache header
   - webhook without `Authorization` → **401**; with a correctly signed
     LiveKit webhook (use `livekit/ingress` locally) → 200
   - `POST /api/users/sync` without JWT → **401**; with JWT whose subject ≠
     body `externalUserId` → **403**; with matching subject → 200
   - `POST /api/follows/{id}` without JWT → **401**
   - `POST /api/livekit/token` with `canPublish:true` for another user's room
     → **403**; signed-out `canPublish:true` → **401**
   - `GET /api/users/recommended` works anonymously and also with a JWT
4. **Webhook signature**: capture one real `ingress_started` webhook (logs or
   a temporary echo server) and confirm `LiveKitWebhookVerifier` accepts it.
   If the deployed LiveKit version changes the claim layout, adapt the
   verifier — do NOT just turn verification off; escalate to the human first.
5. **Actuator**: `/actuator/health` is public (needed for K8s probes) and shows
   no details; `/actuator/env`, `/actuator/beans` etc. must NOT be exposed
   (we only expose `health,info`) — verify with curl.
6. **Docker**: `docker build -t cpstream-backend .` then run the container with
   env vars from `deploy/README.md` and hit `/api/health`. The image must run
   as non-root (uid 10001) and serve uploads from the mounted `UPLOAD_DIR`.
7. **Graceful failure demo**: stop Redis → chat returns 5xx but streams still
   load; stop Postgres → backend is unready (`/actuator/health/readiness` != UP)
   and K8s restarts it. Confirm probes actually trip.

## Known-weak spots to examine (do not rewrite blindly, report findings)

- CORS is a fixed pattern list + `FRONTEND_URL` (comma-separated). Confirm the
  production frontend origin is allowed when you know the final domain.
- `/api/chat/**` is intentionally public (viewers can chat anonymously). The
  identity fields are server-derived; keep it that way.
- Identity model: follow/block/recommended/sync/bio/username all derive the
  actor from the Clerk JWT now (there is no `viewerId` param anymore). Any
  regression that re-introduces a client-supplied actor id is a security bug.
- `POST /api/users/sync` no longer adopts an existing local row by username —
  a username match on a different external id is a 409, deliberately.
- `UserService.getRecommendedUsers` and `searchUsers` load whole tables — fine at
  demo scale, flag if you want pagination later.
- `UserService` throws plain `RuntimeException` for domain errors; the global
  handler maps them to 400. If you convert them to `ResponseStatusException`,
  do it consistently.
- `updateUsername` renames the user but chat messages keep the old
  `senderIdentity` — by design (identity ≠ username).

## Definition of done

- [ ] `./mvnw -B -DskipTests package` succeeds
- [ ] All smoke tests above pass with the compose stack
- [ ] `docker build` + container run verified
- [ ] No secrets in the repo (`git status`, check `.gitignore`)
- [ ] Report: what you verified, what failed, what needs the human
