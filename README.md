# Jimskay Internet Connection (JIC)

Production-oriented remote internet-sharing platform for Android smartphones, pairing an unrooted Android `VpnService` receiver tunnel and userspace provider gateway with a Node.js/TypeScript signaling, session, and zero-knowledge encrypted relay backend.

## Project Structure

- `/app/` — Native Android application (Kotlin + Jetpack Compose, Material 3, Android API 24–37, ARM64 & ARMv7 compatible)
- `/backend/` — Node.js + TypeScript + Express + WebSocket (`ws`) + PostgreSQL + Redis backend and opaque encrypted binary relay (`/ws/relay`)
- `/infrastructure/` — coturn STUN/TURN configuration, Nginx TLS/WSS reverse proxy, VPS deploy script
- `/documentation/` — Architecture, setup, deployment, testing, and security documentation
- `docker-compose.yml` — Full self-hosted server stack
- `.env.example` — Server environment template

## Honest Implementation Status

| Component | Status | Notes |
|---|---|---|
| Android UI (all 11 screens) | Implemented | Splash, Onboarding, Auth, Dashboard, Share, Connect, Connected, Devices, Usage, Settings, History |
| Android Security & Crypto | Implemented | Android Keystore AES-256-GCM credential storage, ECDH P-256 + HKDF-SHA256 + AES-256-GCM tunnel frames |
| Receiver `JicVpnService` | Implemented | Real `VpnService` TUN (`10.88.0.2/24`), userspace IPv4 TCP/UDP parser & proxy, `protect()` loop prevention |
| Provider `ProviderGatewayService` | Implemented | Real foreground service forwarding TCP/UDP streams over upstream network, LAN/loopback blocking, byte/time limits |
| Backend API & WebSocket Hub | Implemented | All requested REST endpoints, 11 WebSocket events, PostgreSQL migration (`001_initial_schema.sql`), replay nonce check |
| Encrypted Relay (`/ws/relay`) | Implemented | Zero-knowledge binary relay forwarding AES-256-GCM frames after server-verified token check |
| Live Two-Phone E2E Internet Sharing | Deployment-dependent | Requires deploying the Docker backend/relay to a public HTTPS/WSS VPS and entering the URL in app Settings |
| Direct P2P Hole-Punching | Deployment-dependent | STUN discovery is live on-device; full ICE direct UDP switching depends on carrier NAT & coturn deployment |

> **Language Note**: Within this build environment, the compilable Android app in `/app/` is built with **Kotlin & Jetpack Compose** (required by the container's Android Gradle toolchain). All networking, `VpnService`, foreground gateway, cryptography, and Room database layers are native Android implementations with no simulated connections or fabricated telemetry.
