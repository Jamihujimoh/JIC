# JIC Deployment & Setup Guide

## 1. Deploy the Backend & Relay Server
1. Provision an Ubuntu 22.04/24.04 VPS with a public domain pointing to its IPv4 address (DNS `A` record).
2. Copy `.env.example` to `.env` and populate strong random values (`openssl rand -hex 32`) for `POSTGRES_PASSWORD`, `JWT_SECRET`, and `TURN_SHARED_SECRET`.
3. Update `PUBLIC_RELAY_WS_URL` (e.g. `wss://jic.yourdomain.com/ws/relay`) and `server_name` in `infrastructure/nginx/jic.conf`.
4. Replace `static-auth-secret` and `realm` in `infrastructure/relay/turnserver.conf`.
5. Obtain TLS certificates via Certbot (`certbot certonly --standalone -d jic.yourdomain.com`).
6. Open firewall ports: `80/tcp`, `443/tcp`, `3478/udp`, `3478/tcp`, `5349/tcp`.
7. Run `./infrastructure/deployment/deploy.sh` (or `docker compose up -d --build`).

## 2. Configure the Android App
1. Build and install the APK (`./gradlew assembleDebug` or `./gradlew assembleRelease` with your signing keystore).
2. Open **Jimskay Connection → Settings → Backend & Relay Server**.
3. Enter your deployed HTTPS URL (e.g. `https://jic.yourdomain.com`). The WSS URL derives automatically.
4. Tap **Save & Test** and verify the green backend connection message.

## 3. Two-Phone Physical Verification Checklist
1. Install JIC on Phone A (provider, active mobile data/Wi-Fi) and Phone B (receiver).
2. Register/sign in on both phones.
3. On Phone A, tap **Share My Internet → Start Sharing Internet**. Note the generated `JIC-XXXX-XXXX` ID or QR code.
4. On Phone B, tap **Connect to Internet**, enter or scan Phone A's ID, tap **Find Provider**, then **Request Connection**.
5. On Phone A, tap **Approve** on the incoming request card.
6. On Phone B, accept the Android **VPN connection request** system dialog.
7. Open a browser on Phone B and visit an IP-check site — confirm it displays Phone A's public IP address.
8. Verify live byte counters increment on both phones, and verify tapping **Disconnect** cleanly ends the tunnel on both devices.
