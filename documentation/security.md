# JIC Security Controls

- **Password Storage**: Server hashes passwords with Node.js `crypto.scryptSync` and per-user random 16-byte salts, verified using `crypto.timingSafeEqual`.
- **Credential Storage on Android**: Auth tokens, device IDs, and ECDH P-256 identity keys are encrypted locally using an Android Keystore AES-256-GCM master key (`SecureCredentialStore`). Backups exclude `jic_secure_store.xml` and `jic_database`.
- **Tunnel Encryption**: Ephemeral session keys derived via HKDF-SHA256 encrypt every TCP/UDP frame with AES-256-GCM and a fresh 12-byte random nonce. The relay server cannot decrypt traffic.
- **Explicit Approval & Replay Protection**: Knowing a `JIC-XXXX-XXXX` ID alone never grants access. Every connection request carries a unique 128-bit cryptographic nonce enforced by a `UNIQUE` database constraint, and requires explicit provider approval.
- **Destination Safety**: Both `TunnelFraming.isDisallowedDestination` on Android and `denied-peer-ip` in `turnserver.conf` block loopback, link-local, metadata (`169.254.0.0/16`), and RFC1918 private LAN addresses so receivers cannot scan a provider's local network.
- **Transport Security**: `network_security_config.xml` enforces HTTPS/WSS in production while permitting loopback (`localhost`, `127.0.0.1`, `10.0.2.2`) for local development only.
- **API Hardening**: Parameterized SQL queries throughout, `zod` input validation, `helmet` headers, `express-rate-limit`, strict CORS allowlist, and `Authorization` header redaction in OkHttp logs.
