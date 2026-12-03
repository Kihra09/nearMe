# nearMe
Offline peer-to-peer messenger (Nearby Connections). No wifi / data needed.

Build: push to GitHub -> Actions -> Releases: nearMe-N.apk (real app), nearMe-A-N (second install for one-phone test).
Signing: keystore comes from repo secret KEYSTORE_B64 (set by ship.sh). Never regenerate it; versionCode = run number,
so every build installs as an update over the previous one.
One-phone test: install A and B, Radio tab: Loopback ON + Start in both; Pairing: Copy mine -> Paste in the other, both ways.
Two phones: Loopback OFF; scan each other's QR (both ways).

Security: HELLO is signed by the Ed25519 identity and carries an ephemeral X25519 key; session key = HKDF(shared secret);
all chat/ACK/streak payloads are AES-GCM with the packet header as associated data. Loopback test: restart BOTH apps to re-handshake.
