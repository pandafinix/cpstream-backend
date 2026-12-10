# FRONTEND AGENT — paste this into the frontend chat

You own the CPStream frontend (Next.js). You do **not** touch the backend repo.
The backend changed a lot to survive a public self-hosted deployment; read
`docs/API_CONTRACT.md` in the backend repo (or ask the human to paste it) and
implement the following. The backend agent and I are coordinating through this
file + the contract — if you need a shape changed, say so in chat instead of
silently diverging.

## Ground rules

1. Never commit secrets. `.env.local` stays local; `NEXT_PUBLIC_*` vars ship to
   the browser — only public values go there.
2. Do not call the LiveKit webhook or any admin route from the browser.
3. Do not read/modify the backend repo. Ask for contract changes instead.
4. After every task: `npm run build` must succeed; describe what you changed,
   what you could not test, and what the human needs to click.

## Context

Backend is now deployed on public Kubernetes with **self-hosted LiveKit**.
Frontend stays on Vercel (or wherever it is). New backend guarantees you can
rely on — see contract doc for exact shapes.

## Tasks (in order)

### 1. Chat identity
- Signed-in users: send `senderIdentity` = Clerk `user.id`, `senderName` =
  display name (as today).
- Signed-out viewers: **once per session**, `POST /api/chat/anonymous-identity`
  → store `{ identity, name }` in `sessionStorage`. Send those on every message.
- Chat UI: render `senderName` + a small monospace `senderShortId`
  (exactly what the backend returns) on every message — e.g. `alice · a1b2c3d4`.
- Clicking a **non-anonymous** message author navigates to
  `senderProfileUrl` (i.e. `/profile/<username>`). Clicking an **anonymous**
  author does nothing (no profile exists). Style anonymous badges differently.
- Show a `429` response as "You're sending messages too fast" toast, and a
  `403` as the `message` from the server (e.g. "Chat is disabled for this
  stream") — that means the streamer turned chat off or enabled followers-only
  chat and you don't follow.
- Delayed chat is enforced server-side — no client timer needed; if chat was
  delayed, messages simply appear 15+ seconds after being sent.
- Do not display `senderIdentity` raw to users — use `senderShortId`.

### 2. Profile view from chat
- Ensure the profile route handles the linked username and shows avatar,
  username, bio, follower count, follow/unfollow + block buttons (signed-in
  only, never for your own profile).
- If no profile page exists yet, build a minimal one at `/profile/[username]`.

### 3. Stream thumbnails
- Dashboard: file picker (PNG/JPEG/WebP/GIF, ≤ 2 MB, client-side check too)
  → `POST /api/streams/{streamId}/thumbnail` with `FormData` field `file`.
- Show the returned `thumbnailUrl` immediately; remember it is a **relative**
  path (`/uploads/...`) — render as `${NEXT_PUBLIC_BACKEND_URL}${thumbnailUrl}`.
- Also keep the "paste image URL" option mapping to
  `PATCH /api/streams/{streamId}` with `{ "thumbnailUrl": "..." }`.
- Stream listing/watch page: `<img src={thumb}>` with a neutral grey
  placeholder box when `thumbnailUrl` is null. Lazy-load images.

### 4. Anonymous viewers
- No Clerk session → still allowed to watch and chat (read + anonymous send).
- Hide: follow/block buttons, "edit profile", dashboard link.
- Keep: browse streams, watch, chat with random id, click nothing to profiles.

### 5. Environment (matches the frontend repo's `.env.example`)
```
NEXT_PUBLIC_BACKEND_URL=http://localhost:8080   # prod: https://api.<domain>
NEXT_PUBLIC_LIVEKIT_WS_URL=ws://localhost:7880  # prod: wss://livekit.<domain>
```
- LiveKit connect must use `NEXT_PUBLIC_LIVEKIT_WS_URL`, and the Clerk
  production keys must be set in the hosting env (Vercel). Both are the human's job.
- `.env.example` also defines `UPLOADTHING_SECRET`/`UPLOADTHING_APP_ID` — the
  repo already uses UploadThing for hosted uploads. You may use UploadThing
  for thumbnails instead of the backend endpoint; if you mix both, document
  which is canonical in `docs/API_CONTRACT.md` (backend endpoint recommended
  when self-hosting everything, so the feature works with zero external
  dependencies and no third-party account).
- Prisma's `postinstall` (`prisma generate`) needs `DATABASE_URL` present in
  `.env.local` (no live DB is needed at generate time). NOTE: the checked-in
  `prisma/schema.prisma` targets **MySQL** — if any runtime code path actually
  queries via Prisma, the app needs a real MySQL instance and a dummy URL
  will fail at runtime. If you hit that, stop and ask the human.
- If you render thumbnails with `next/image` (not plain `<img>`), add the
  backend origin (and `localhost:8080`) to `images.remotePatterns` in
  `next.config.js`, or the images will 400.

### 6. Calls that changed auth / signature (breaking)

- `POST /api/users/sync` — **must** send `Authorization: Bearer <clerk token>`.
  Body `externalUserId` must equal the JWT subject, or 403.
- `GET /api/users/recommended` — **no `viewerId` param**; send the JWT instead
  (anonymous = full list, signed-in = filtered list).
- Follows/blocks — **no `viewerId` param anywhere**; send the JWT. Affected:
  `GET/POST/DELETE /api/follows*`, `GET/POST/DELETE /api/blocks*`.
  `GET .../count` (public) and `GET .../status` (public, returns false for anon) unchanged in shape.
- `POST /api/livekit/token` — client `identity` is ignored; server assigns it.
  `canPublish:true` only works when `roomName` is your own username.
- Bio/username edit — JWT must match the profile owner, or 403.

### 7. Demo hardening (cheap, high value)
- Every backend fetch: timeout + friendly error state ("Backend unreachable")
  instead of an infinite spinner or white screen.
- Error responses are `{ status, message }` — toast `message` when 4xx,
  generic "Something went wrong" when 5xx.
- The live badge should poll or refresh reasonably; don't hammer — 5–10s poll
  while on the watch page is fine.

## Definition of done

- [ ] `npm run build` passes
- [ ] Signed-in chat shows id + clickable profile → lands on profile page
- [ ] Incognito chat shows `Anonymous NNNN · <shortid>`, non-clickable
- [ ] Thumbnail upload works from dashboard; image visible after reload
- [ ] Pasted thumbnail URL works too
- [ ] `.env.local` not committed; nothing secret in the repo
- [ ] You did NOT modify the backend repo

## You report back (to the human)

1. What you changed (files + why)
2. What you could not test locally and why
3. Exact clicks the human must verify for the demo checklist
