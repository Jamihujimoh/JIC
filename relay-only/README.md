# JIC Database-Free Relay (`relay-only`)

This tiny server needs **no database, no PostgreSQL, and no Redis**. It simply pairs Phone A (`provider`) and Phone B (`receiver`) that share the same session ID and matching secret token, and forwards opaque AES-256-GCM encrypted binary packets between them.

## Free 2-minute deploy on Render (`$0`)
1. Push this project to GitHub.
2. Go to **render.com** → **New → Web Service** (or Blueprint using `relay-only/render.yaml`).
3. Set **Root Directory** to `relay-only`, **Build Command** to `npm install --omit=dev`, and **Start Command** to `node server.js`.
4. After deploy finishes, copy your address and use:
   - `wss://YOUR-APP-NAME.onrender.com/ws/relay`
5. *(Optional hardening)* Set `RELAY_SECRET` in Render's Environment Variables if issuing HMAC-signed relay tokens.

## Run locally for free testing
```bash
cd relay-only
npm install
node server.js
```
Then expose port `8080` with Cloudflare Quick Tunnel (`cloudflared tunnel --url http://localhost:8080`) or ngrok.
