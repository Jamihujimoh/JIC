# JIC Architecture

## Unrooted Android Internet Sharing Model
Ordinary unrooted Android devices do **not** allow arbitrary kernel IP forwarding/NAT (`iptables MASQUERADE`). Therefore JIC uses a verified userspace proxy tunnel architecture:

1. **Receiver Phone (Phone B)**:
   - Runs `JicVpnService` (`VpnService`, TUN `10.88.0.2/24`, default route `0.0.0.0/0`, DNS `1.1.1.1`/`8.8.8.8`, MTU `1280`).
   - Uses `protect(socket)` + `addDisallowedApplication(packageName)` so relay traffic bypasses the TUN interface (preventing routing loops).
   - Parses outbound IPv4 TCP/UDP packets in `Ipv4PacketParser.kt` and translates them into `TunnelFraming` binary frames encrypted with AES-256-GCM.
2. **Backend & Encrypted Relay (`/backend`)**:
   - Coordinates user auth, device registration, unique `JIC-XXXX-XXXX` IDs, explicit approval, and short-lived relay tokens.
   - `/ws/relay` forwards opaque encrypted binary frames between the authenticated provider and receiver without possessing the session encryption key.
3. **Provider Phone (Phone A)**:
   - Runs `ProviderGatewayService` (`foregroundServiceType="dataSync"`) without touching `VpnService`, so Phone A keeps using its own internet normally.
   - Decrypts frames, blocks private/loopback/metadata destination IPs (preventing LAN scanning), enforces configured data/duration caps, and opens outbound TCP `Socket`s / UDP `DatagramSocket`s on Phone A's active upstream network.

## Known Limitations on Unrooted Android
- ICMP (`ping`) and raw IPv4/IPv6 sockets are not proxied by the initial userspace TCP/UDP multiplexer.
- Full WireGuard kernel throughput and TCP SACK/window scaling require native `tun2socks`/`gVisor` or rooted IP forwarding if multi-hundred-Mbps throughput is needed later.
- **Note**: In the receiver workflow, Phone B still needs a minimal transport link (e.g. restricted carrier, captive/zero-rated link, or relay-reachable connection) to reach the JIC relay server across the internet unless paired over an alternative bearer.
