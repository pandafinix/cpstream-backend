# CPStream API Contract (backend ↔ frontend)

Single source of truth for the HTTP contract between the frontend and this
backend. If you change an endpoint shape, change it **here first**, then in
code, and tell the other agent.

Base URL: `NEXT_PUBLIC_BACKEND_URL` (e.g. `http://localhost:8080`,
`https://api.yourdomain.com`).

Auth: Clerk JWT in `Authorization: Bearer <token>` for protected routes.

Error body (all non-2xx):

```json
{ "timestamp": "2026-12-10T12:00:00Z", "status": 400, "message": "Human readable message" }
```

---

## Chat

### POST /api/chat/anonymous-identity  — PUBLIC

Issues a throwaway identity for viewers who are not signed in.

**Response 200**
```json
{ "identity": "anon-3f9a2b7c11", "name": "Anonymous 4821" }
```

Frontend rules:
- Call this once per session (store in `sessionStorage`).
- Send `identity` as `senderIdentity` and `name` as `senderName` on every message.
- Anonymous identities look like `anon-<hex>`; never send a Clerk id as
  `senderIdentity` for signed-out viewers.

### POST /api/chat/messages  — PUBLIC

Send a chat message.

**Request**
```json
{ "roomName": "someuser", "senderIdentity": "user_2abc... | anon-3f9a2b7c11", "senderName": "Some Name", "message": "hello" }
```

**Response 200**
```json
{
  "id": "uuid",
  "roomName": "someuser",
  "senderIdentity": "user_2abc...",
  "senderShortId": "2abc…",        // last 8 chars of identity, display-safe
  "senderName": "Some Name",
  "senderUserId": "internal-uuid", // null for anonymous
  "senderUsername": "someuser",    // null for anonymous
  "senderProfileUrl": "/profile/someuser",  // null for anonymous
  "anonymous": false,
  "message": "hello",
  "createdAt": "2026-12-10T12:00:00"
}
```

Notes:
- Rate limited: `429` with `"You are sending messages too fast"` after
  `CHAT_RATE_LIMIT_MAX_MESSAGES` within `CHAT_RATE_LIMIT_WINDOW_SECONDS`.
  Show a "slow down" toast on the client.
- `roomName` must be an existing streamer's username, or you get `404`.
- **403** when the streamer disabled chat (`isChatEnabled=false`) or when
  chat is followers-only and the sender doesn't follow them
  (anonymous viewers can never pass followers-only chat).
- Delayed chat (`isChatDelayed=true`) is enforced server-side: readers only
  receive messages older than ~15 seconds. Nothing to configure client-side.
- `senderName` is clamped to 60 chars, `message` to 500 (over → 400).
- The server decides `anonymous`, `senderUserId`, `senderUsername`,
  `senderProfileUrl` — the client must not send or override them.

### GET /api/chat/messages/{roomName}  — PUBLIC

Returns the last 50 messages (oldest first). Same response shape as above.

---

## Streams

### POST /api/streams/{streamId}/thumbnail  — AUTH (stream owner)

`multipart/form-data`, field name **`file`**. PNG/JPEG/WebP/GIF, max **2 MB**.

**Response 200** → `StreamResponse` (same shape as GET /api/streams/user/{username})
with `thumbnailUrl` set to `/uploads/<file>` (a **relative** path — prefix it
with `NEXT_PUBLIC_BACKEND_URL` when rendering).

Errors: 400 (no file / bad path), 403 (not your stream), 404 (no such stream),
413 (too big), 415 (not an image).

### PATCH /api/streams/{streamId}  — AUTH (stream owner)

```json
{ "name": "...", "thumbnailUrl": "https://… or /uploads/…", "isChatEnabled": true, "isChatDelayed": false, "isChatFollowersOnly": false, "platform": "leetcode", "difficulty": "easy", "language": "cpp" }
```
All fields optional. `name` must be 1–200 chars.

### GET /api/streams | /api/streams/live | /api/streams/search?term=  — PUBLIC

`StreamResponse[]` — `thumbnailUrl` may be `null` (show a placeholder) or a
relative `/uploads/...` path (prefix with backend URL) or an absolute URL.

### GET /api/streams/user/{username}  — PUBLIC
### GET /api/streams/user/{username}/keys  — AUTH (owner only)

---

## Users / profiles

### GET /api/users/{username}  — PUBLIC
`{ "id", "externalUserId", "username", "imageUrl", "bio" }`

Used for the profile page linked from chat (`senderProfileUrl`).

### POST /api/users/sync  — AUTH (JWT subject must equal body `externalUserId`)
Creates the user on first sign-in and a Stream row. **The frontend MUST call
this with the Clerk JWT in the Authorization header** (previously it worked
anonymously — that hole is closed). Existing rows are updated, never
"adopted" by username.

### PATCH /api/users/{userId}/bio  — AUTH (owner only)
### PATCH /api/users/{userId}/username  — AUTH (owner only)

### GET /api/users/recommended  — PUBLIC (optionally filtered)
No query params. Send the JWT if signed in: the list is filtered by your
follows/blocks. Anonymous callers get the unfiltered list.

---

## Follow / block

Identity comes from the JWT — there is **no `viewerId` query parameter
anymore** (passing one does nothing).

| Endpoint | Auth | Notes |
|---|---|---|
| GET /api/follows | AUTH | List users the viewer follows |
| POST /api/follows/{targetUserId} | AUTH | `targetUserId` = local user id from GET /api/users/{username} |
| DELETE /api/follows/{targetUserId} | AUTH | |
| GET /api/follows/{targetUserId}/count | PUBLIC | follower count |
| GET /api/follows/{targetUserId}/status | PUBLIC | `false` for anonymous viewers |
| GET /api/blocks | AUTH | List blocked users |
| POST /api/blocks/{targetUserId} | AUTH | Also removes follow in both directions |
| DELETE /api/blocks/{targetUserId} | AUTH | |
| GET /api/blocks/{targetUserId}/status | PUBLIC | `false` for anonymous viewers |

Errors: 401 if not signed in (auth endpoints), 403 when acting on someone
else's stuff, 404 when target doesn't exist.

---

## LiveKit

### POST /api/livekit/token  — PUBLIC
`{ "roomName": "someuser", "identity": "ignored", "name": "Display Name", "canPublish": false }`
→ `{ "token": "...", "serverUrl": "wss://livekit.yourdomain.com" }`

Server-enforced identity rules:
- Signed-in users always join as their Clerk subject (client `identity` is ignored).
- `canPublish: true` requires sign-in AND `roomName == your username` (you can
  only stream your own room). Publishers get 401/403 otherwise.
- Anonymous viewers get a random `anon-*` identity automatically.

`serverUrl` in the response is the public URL from backend config
(`LIVEKIT_PUBLIC_WS_URL`); the frontend may simply use its own
`NEXT_PUBLIC_LIVEKIT_WS_URL` instead — both must point at the same LiveKit origin.

### POST /api/livekit/ingress  — AUTH (owner)
Creates (or reuses) the RTMP ingress. Response includes `serverUrl` +
`streamKey` **for the owner only** — never shown to viewers.

### POST /api/livekit/webhook  — PUBLIC but SIGNED
LiveKit → backend. Verified with the LiveKit API secret (JWT + sha256 body
checksum). **Unsigned requests get 401.** The frontend never calls this.

---

## Ops endpoints

| Endpoint | Purpose |
|---|---|
| GET /api/health | Plain liveness ("CPStream backend is running") |
| GET /actuator/health | Overall health (UP/DOWN detail-free) |
| GET /actuator/health/liveness, /readiness | Kubernetes probes |
| GET /uploads/** | Public thumbnail files (1h cache) |
