# Free / No-Upgrade Deployment Guide for GMart

Your Railway trial has expired, so Railway blocks new projects until a plan is selected. Below are the recommended **no-upgrade (\$0)** options to deploy GMart right now with **only `ADMIN_*` configured** (Razorpay and Gemini left blank).

---

## Option A — Full Stack on One Free VPS (Recommended)

Run all 7 Spring Boot services + MySQL + Redis + Angular SSR frontend on one **Oracle Cloud Always Free** ARM VM (Ubuntu 22.04/24.04) — or any Linux VPS with 4+ GB RAM.

1. On the VPS, install Docker Engine + Compose v2 + nginx + certbot:
   ```bash
   curl -fsSL https://get.docker.com | sh
   sudo apt-get update && sudo apt-get install -y nginx certbot python3-certbot-nginx
   ```
2. Clone both repos side by side:
   ```bash
   git clone https://github.com/Shamdalkhokad123/gmart-microservices.git
   git clone -b feature/microservices-razorpay https://github.com/Shamdalkhokad123/DemoGmart.git
   ```
3. Run the automated deploy script (defaults to **lite mode** without Kafka, prompts only for `ADMIN_*`, generates strong `JWT_SECRET`, `INTERNAL_TOKEN`, and DB passwords automatically, and leaves Razorpay/Gemini blank):
   ```bash
   cd gmart-microservices
   chmod +x deploy/deploy-vps.sh
   ./deploy/deploy-vps.sh
   ```
   *(Pass `--with-kafka` later if you want the Kafka container enabled.)*
4. Put nginx + HTTPS in front of `127.0.0.1:8080` (`/api/`) and `127.0.0.1:4000` (`/`):
   - Copy `deploy/nginx.prod.conf.example` to `/etc/nginx/sites-available/gmart`, replace `<your-domain>`, enable the site, then run:
     ```bash
     sudo certbot --nginx -d <your-domain>
     ```
5. After confirming you can log in as admin, remove `ADMIN_PASSWORD` from `.env`.

---

## Option B — Frontend Only on a Free Host

`DemoGmart/frontend` is an **Angular 17 SSR** app (Node 20 Express server on port `4000`). If you want to deploy just the frontend first on a free container host (e.g., Render Free Web Service using `DemoGmart/frontend/Dockerfile`):

- **Build**: `Dockerfile` inside `frontend/`
- **Port**: `4000`
- **Environment variables when backend is on a different domain**:
  - `CSP_EXTRA_CONNECT=https://<your-api-domain>` (required by `frontend/server.ts`)
  - On `api-gateway`: `ALLOWED_ORIGINS=https://<your-frontend-domain>`

---

## Option C — Test the Production Stack Locally in Docker

From PowerShell on your PC (with Docker Desktop running):

```powershell
cd C:\Projects\Java-Spring\Gmart\gmart-microservices
# Fill in JWT_SECRET, INTERNAL_TOKEN, DB passwords, and ADMIN_* in .env (ADMIN_PASSWORD >= 12 chars)
# Leave RAZORPAY_* and GEMINI_API_KEY blank for COD-only / no-AI startup
docker compose -f docker-compose.prod.yml -f docker-compose.lite.yml up -d --build

# Angular SSR frontend on the same network
docker build -t gmart/frontend C:\Projects\Java-Spring\Gmart\DemoGmart\frontend
docker run -d --restart unless-stopped --name gmart-frontend --network gmart `
  -p 127.0.0.1:4000:4000 -e API_ORIGIN=http://api-gateway:8080 gmart/frontend
```

---

## Enabling Razorpay, Gemini, or Railway Later

- **Razorpay**: Add `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, and `RAZORPAY_WEBHOOK_SECRET` to `.env`, then re-run `docker compose -f docker-compose.prod.yml -f docker-compose.lite.yml up -d payment-service`.
- **Gemini**: Add `GEMINI_API_KEY` to `.env` and recreate `catalog-service` and `assistant-service`.
- **Managed MySQL / Redis / Railway**: All services now read `DB_PORT` (default `3306`), `REDIS_PORT` (default `6379`), and `REDIS_PASSWORD` (default empty), so they work directly with external managed databases and Railway if you upgrade later.
