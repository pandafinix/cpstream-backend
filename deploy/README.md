# CPStream Deployment Runbook

From "it crashed in the demo" to a public, self-hosted Kubernetes deployment.

**Architecture**

```txt
OBS --RTMP--> livekit-ingress (:1935)
                   |
                   v
             livekit-server (:7880 ws/wss, :7881 rtc-tcp, UDP 50000-50100)
                   |  webhook (signed JWT)
                   v
Browser --https--> nginx-ingress --+--> backend (Spring Boot, :8080)
                                   +--> (frontend is deployed separately, e.g. Vercel)

backend --> PostgreSQL (PVC), Redis, /uploads (PVC)
```

Two paths below. **Do Local first, always** — it catches 90% of breakage before
you touch a server.

---

## Part A — Local full-stack sanity run (do this first)

Prereq: Docker + Docker Compose on the machine that runs the demo laptop/PC.

```bash
cd deploy
# required - the backend refuses to boot without these (this is a classic
# "works on my machine, crashes in deploy" cause):
cp .env.example .env   # then edit the two CLERK_* values
docker compose up --build

# (or set them inline:
#   CLERK_ISSUER=... CLERK_JWKS_URL=... docker compose up --build)
```

Checks:

```bash
curl http://localhost:8080/api/health
curl http://localhost:8080/actuator/health
curl http://localhost:8080/api/streams/live
```

Then point the frontend at `http://localhost:8080` and run the full demo flow:

1. Sign in (Clerk dev instance), open the dashboard.
2. Create the streaming connection, copy the RTMP `serverUrl` + `streamKey`.
3. OBS → Settings → Stream → Server = `rtmp://localhost:1935/live`, Stream Key = from dashboard.
4. Start streaming → backend flips `isLive` via webhook → live badge appears.
5. Chat: registered users see their id + clickable profile; incognito window = random `anon-xxxxxx` id.
6. Upload a thumbnail in the dashboard → image shows on the stream page.

If something fails here, fix it here. Do not debug on the server.

---

## Part B — Public deployment on a cheap VPS with k3s (the "ubernets" path)

This is the cheapest real Kubernetes setup that is publicly usable — what most
people mean by "Kubernetes on a budget". A $5–12/mo VPS (Hetzner, DigitalOcean,
Vultr, Linode...) is enough for a demo-scale app.

### 1. Get a server

Ubuntu 24.04, 2 vCPU / 4 GB RAM minimum (2 GB works, tight). Open these ports
in the provider firewall **and** `ufw`:

| Port(s)              | Proto | Why                          |
| -------------------- | ----- | ---------------------------- |
| 22                   | tcp   | SSH                          |
| 80, 443              | tcp   | HTTP→HTTPS, ingress + TLS    |
| 7880, 7881           | tcp   | LiveKit WebSocket / RTC-TCP  |
| 3478                 | udp   | TURN/STUN                    |
| 50000–50100          | udp   | WebRTC media                 |
| 1935                 | tcp   | RTMP ingest (OBS)            |

### 2. Install k3s

```bash
curl -sfL https://get.k3s.io | sh -
sudo cat /etc/rancher/k3s/k3s.yaml   # kubeconfig; copy to your laptop as ~/.kube/config and fix the server IP
```

k3s ships with Traefik; we use **ingress-nginx** instead for predictable WS +
cert-manager behavior:

```bash
kubectl apply -f https://raw.githubusercontent.com/kubernetes/ingress-nginx/controller-v1.11.2/deploy/static/provider/cloud/deploy.yaml
```

### 3. cert-manager + Let's Encrypt (TLS)

```bash
kubectl apply -f https://github.com/cert-manager/cert-manager/releases/download/v1.16.2/cert-manager.yaml
kubectl wait --for=condition=Available deployment --all -n cert-manager --timeout=300s
```

ClusterIssuer (only needed once):

```yaml
apiVersion: cert-manager.io/v1
kind: ClusterIssuer
metadata:
  name: letsencrypt-prod
spec:
  acme:
    server: https://acme-v02.api.letsencrypt.org/directory
    email: you@example.com
    privateKeySecretRef:
      name: letsencrypt-prod-key
    solvers:
      - http01:
          ingress:
            class: nginx
```

### 4. Point a domain at it

Create DNS A records → VPS IP:

```
api.yourdomain.com     A   1.2.3.4
livekit.yourdomain.com A   1.2.3.4
```

No domain? Use `sslip.io` (works with Let's Encrypt):
`api.1-2-3-4.sslip.io` and `livekit.1-2-3-4.sslip.io`.
Bare IPs will **not** get certificates.

### 5. Build & push the backend image

```bash
docker build -t docker.io/YOURUSER/cpstream-backend:latest .
docker push docker.io/YOURUSER/cpstream-backend:latest
```

(Edit `deploy/k8s/backend.yaml` → `image:` accordingly.)
No registry account? `sudo k3s ctr images import cpstream-backend.tar` after
`docker save` — works, but you re-import on every update.

### 6. Fill in the config

Edit before applying:

| File                  | Change                                              |
| --------------------- | --------------------------------------------------- |
| `k8s/configmap.yaml`  | `FRONTEND_URL`, webhook URL in `livekit.yaml`, `api_key:` under `webhook:` |
| `k8s/secret.example.yaml` | → copy to `secret.yaml`, or use `kubectl create secret` (below) |
| `k8s/backend.yaml`    | `image:`                                            |
| `k8s/ingress.yaml`    | `api.example.com` / `livekit.example.com` → your hosts |

Create the secret imperatively (recommended — nothing on disk):

```bash
kubectl -n cpstream create secret generic cpstream-secrets \
  --from-literal=DATABASE_USERNAME=cpstream \
  --from-literal=DATABASE_PASSWORD='a-strong-password' \
  --from-literal=LIVEKIT_API_KEY='mykey' \
  --from-literal=LIVEKIT_API_SECRET='a-very-long-random-secret-min-32-chars' \
  --from-literal=LIVEKIT_KEYS='mykey: a-very-long-random-secret-min-32-chars' \
  --from-literal=CLERK_ISSUER='https://YOUR-CLERK.clerk.accounts.dev' \
  --from-literal=CLERK_JWKS_URL='https://YOUR-CLERK.clerk.accounts.dev/.well-known/jwks.json'
```

Generate a LiveKit key pair (or use any long random strings):

```bash
# any 32+ char random string works for the secret
openssl rand -hex 32
```

### 7. Apply & verify

```bash
kubectl apply -k deploy/k8s
kubectl -n cpstream get pods -w          # wait for Running / Ready
kubectl -n cpstream logs deploy/backend  # watch for "Started BackendApplication"
curl https://api.yourdomain.com/api/health
curl https://api.yourdomain.com/actuator/health
```

Watch the ingress controller for the certificate:

```bash
kubectl -n ingress-nginx get svc ingress-nginx-controller   # EXTERNAL-IP = VPS IP on k3s/ServiceLB
kubectl -n cpstream get certificate,order,challenge
```

### 8. OBS / frontend config

* Frontend env: `NEXT_PUBLIC_BACKEND_URL=https://api.yourdomain.com`,
  `NEXT_PUBLIC_LIVEKIT_WS_URL=wss://livekit.yourdomain.com`
* OBS → Server: `rtmp://livekit.yourdomain.com:1935/live` — wait, RTMP is **TCP/1935 on the raw node IP**
  (`rtmp://<VPS-IP>:1935/live`) unless you also proxy RTMP (you can't via HTTP ingress).
  Use the raw IP or a DNS A record for `rtmp.yourdomain.com`. This is normal for RTMP.
* Clerk (production instance): add `yourdomain.com` / the frontend domain to
  allowed origins & authorized parties, or auth will fail on the deployed site.

### 9. LiveKit notes (self-hosted specifics)

* `LIVEKIT_KEYS` env (spilled from the secret) is how the server learns its keys.
  If your livekit-server version ignores that env var, put the `keys:` block
  directly in `livekit.yaml` instead (it's config, not user data — still keep it out of git).
* Webhook URL in `k8s/configmap.yaml` must be reachable from the cluster and
  must match the public backend route. Signature verification stays ON
  (`LIVEKIT_WEBHOOK_VERIFY=true`) — the endpoint is internet-facing.
* `use_external_ip: true` relies on STUN. If viewers connect but get no video,
  set a fixed `node_ip: <VPS-PUBLIC-IP>` under `rtc:` in the ConfigMap.
* Pin the `livekit-server` / `ingress` image tags to real releases at deploy
  time — the ones in the YAML are placeholders that may not exist.

---

## Part B½ — Oracle Cloud Always Free (truly $0 public deployment)

The Ampere A1 ARM capacity (up to **4 OCPUs / 24 GB RAM total**, **10 TB egress/month**) is enough for the whole stack on a public IP, forever free. Caveats (real ones):

- Signup needs a credit/international debit card; Oracle puts a **temporary ~$1 verification hold** on it (auto-released). IN cards sometimes get rejected for verification.
- Free ARM capacity in Mumbai/Hyderabad is frequently exhausted — you may need to try another home region or retry instance creation over hours. Popular discussions/scripts automate capacity retries.
- It's **ARM64**, not x86-64. Both paths below must respect that.

**Build strategy for ARM64:** simplest is to build the backend image *on the VM itself* (`sudo apt install -y docker.io docker-compose-v2`, then `docker build`). Building from Windows works too:

```bash
docker buildx build --platform linux/arm64 -t YOURUSER/cpstream-backend:latest --push .
```

Temurin base images and `livekit/livekit-server`/`livekit/ingress` are multi-arch — just confirm the pulled tag actually has arm64 on Docker Hub.

### Path 1 — Single VM + docker compose (fastest to a public demo)

1. Create Ampere A1 (e.g. 2 OCPU / 12 GB) Ubuntu 24.04 instance. Save the SSH key.
2. **Open ports in BOTH places** (this is the #1 gotcha on Oracle):
   - **VCN Security List / NSG** ingress rules: TCP `80,443,7880,7881,1935`; UDP `3478,50000-50100`.
   - **OS firewall**: Oracle images ship with iptables REJECT rules. On Ubuntu: `sudo ufw allow 80,443/tcp && sudo ufw allow 7880,7881/tcp && sudo ufw allow 3478/udp && sudo ufw allow 1935/tcp && sudo ufw allow 50000:50100/udp && sudo ufw reload`
3. `git clone` the repo, `cd deploy`, edit `livekit/livekit.yaml`: set `use_external_ip: true` (or `node_ip: <PUBLIC_VM_IP>`), and generate real keys (`openssl rand -hex 32` for the secret).
4. Set real secrets (CLERK_*, DB password) in the compose env or a `.env` file next to it.
5. `docker compose up -d` → point OBS at `rtmp://<PUBLIC_VM_IP>:1935/live`, frontend env `NEXT_PUBLIC_BACKEND_URL=http://<PUBLIC_VM_IP>:8080` — demo done. Add TLS later (Caddy/Let's Encrypt) for the `wss://` URL.

### Path 2 — Same VM + k3s (the Kubernetes learning artifact)

Do this only after Path 1 works end-to-end. See Part B steps 2–9 above: install k3s, ingress-nginx, cert-manager, apply `kubectl apply -k deploy/k8s`. `hostNetwork: true` in our manifests is what makes WebRTC UDP work on a single node — do not "fix" it to ClusterIP. `use_external_ip: true` in the LiveKit ConfigMap; if media connects but shows black video, set a fixed `node_ip: <PUBLIC_VM_IP>`.

### Notes / corrections vs. generic advice

- Self-hosted LiveKit on a **single node does NOT need Redis** — Redis is only for multi-node coordination. (We run Redis anyway for our own chat rate limiting.)
- OKE (managed Kubernetes) control plane is free, but worker nodes consume your Always Free compute; for one node, k3s is simpler and equally good for the résumé.
- Render/Vercel/Fly cannot carry WebRTC media (no raw UDP) — the backend can boot there but viewers would get signalling with no video. Don't bother.

---

## Part C — Managed Kubernetes (DOKS / GKE / AKS)

Same manifests, two differences:

1. `hostNetwork: true` does not exist/doesn't work on managed node pools.
   Set `hostNetwork: false` in `livekit.yaml` and expose media via a
   `Service type: LoadBalancer` with ports 7881/TCP, 3478/UDP, 50000–50100/UDP,
   and 7880/TCP (or keep WS on the ingress and LB only for media).
2. `storageClassName`: use the provider default (DOKS: `do-block-storage`,
   GKE: `standard-rwo`, AKS: `managed-csi`). PVCs as written usually just work.

Managed KBs also give you real cloud LoadBalancers which handle UDP — RTMP/WebRTC
become significantly more reliable for a public audience.

---

## Env var reference (backend)

| Var                        | Required | Default (example props)              | Notes                              |
| -------------------------- | -------- | ------------------------------------ | ---------------------------------- |
| PORT                       | no       | 8080                                 |                                    |
| DATABASE_URL               | yes      | jdbc:postgresql://localhost:5432/cpstream |                               |
| DATABASE_USERNAME          | yes      |                                      |                                    |
| DATABASE_PASSWORD          | yes      |                                      |                                    |
| REDIS_HOST / REDIS_PORT    | yes      | localhost / 6379                     |                                    |
| SPRING_DATA_REDIS_PASSWORD | no       | (unset)                              | set if Redis requires AUTH         |
| LIVEKIT_WS_URL             | yes      | ws://localhost:7880                  | in-cluster: ws://livekit-server:7880 |
| LIVEKIT_PUBLIC_WS_URL      | no       | (falls back to LIVEKIT_WS_URL)       | public wss:// origin for the browser, returned in viewer tokens |
| LIVEKIT_API_KEY            | yes      |                                      |                                    |
| LIVEKIT_API_SECRET         | yes      |                                      |                                    |
| LIVEKIT_WEBHOOK_VERIFY     | no       | true                                 | keep true in prod                  |
| FRONTEND_URL               | no       | http://localhost:3000                | comma-separated origins allowed    |
| CLERK_ISSUER               | yes      |                                      | Clerk JWT issuer                   |
| CLERK_JWKS_URL             | yes      |                                      | Clerk JWKS endpoint                |
| UPLOAD_DIR                 | no       | ./uploads (Dockerfile: /data/uploads)| mount a PVC here in k8s            |
| CHAT_RATE_LIMIT_WINDOW_SECONDS | no   | 10                                   |                                    |
| CHAT_RATE_LIMIT_MAX_MESSAGES   | no   | 5                                    |                                    |

---

## Demo-day checklist

- [ ] `docker compose up --build` works end-to-end locally the same day
- [ ] `curl https://api…/actuator/health` → `{"status":"UP"}`
- [ ] OBS → published RTMP → LIVE badge visible without refresh
- [ ] Thumbnail upload → visible on listing + stream page
- [ ] Chat shows own id; incognito window chats as random `anon-` id
- [ ] Anonymous profile click does nothing (no profile exists)
- [ ] Redis is running (rate limit works — spam 6 msgs fast → 429)
- [ ] Clerk production keys are live on the deployed domain
- [ ] Logs: `kubectl -n cpstream logs -f deploy/backend`

## LinkedIn angle

Self-hosted LiveKit on k8s + ingress-nginx + cert-manager + Let's Encrypt is the
post content people actually engage with. Mention: why you self-hosted
(cost/exhaustion of managed quota), the WebRTC UDP exposure problem on k8s,
webhook signature verification, PVC-backed uploads, K8s probes via actuator.

## What never gets committed

`application.properties`, `deploy/k8s/secret.yaml`, `.env*`, `uploads/`, `*.dump` —
all git-ignored. The example files are templates only.
