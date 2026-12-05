# Instant — architecture & starter implementation

This implements the **Phase 1 "Secure prototype"** slice of the PRD's own delivery roadmap
(§11): QR pairing, SAS confirmation, encrypted chunked transfer of a file, and the Compose
screen shells around it — built as a real Clean Architecture Android project, with the
security-critical core actually compiled and tested in this environment.

## Module map

```
core/model        pure Kotlin — domain models, TransferState state machine
core/crypto       pure Kotlin — X25519 handshake, SAS derivation, AES-256-GCM chunk AEAD
core/protocol     pure Kotlin — invitation/handshake orchestration, chunk framing, manifest signing
core/transfer     pure Kotlin — chunker, resumable sender/receiver, integrity verification
core/smoketest    pure Kotlin — end-to-end scenarios over the four modules above (see below)

connectivity/      Android — LocalTransportLink interface + Wi-Fi Direct / Hotspot / BLE adapters
data/              Android — Room (history + 24h resume records), SAF file/folder source
feature/pairing/   Android — Compose QR + SAS screen, PairingViewModel
feature/send/      Android — Compose selection/review screen, SendViewModel
feature/receive/   Android — Compose incoming-approval + progress screen, ReceiveViewModel
app/               Android — Hilt wiring, nav graph, Home screen, manifest/permissions
```

`core/*` has **zero Android dependencies on purpose** — it's the part of the app where a bug is
a security bug (handshake, SAS, AEAD framing, resume, state transitions), so it needs to be
testable without an emulator. Everything under `connectivity/`, `data/`, `feature/*`, and `app/`
depends only on `core/*`'s public API, never the reverse.

## What was actually built and tested in this environment

This sandbox has a JVM (OpenJDK 21) and a standalone `kotlinc`, but **no Android SDK and no
network access to Google's Maven repo** — so a full Gradle/Android build isn't possible here.
What *is* possible, and what I did:

```
kotlinc core/model/.../Models.kt core/crypto/.../Crypto.kt core/protocol/.../Protocol.kt \
         core/transfer/.../TransferEngine.kt core/smoketest/.../SmokeTests.kt \
         -include-runtime -d build/instant-core-smoketest.jar
java -jar build/instant-core-smoketest.jar
```

21/21 checks passed, covering:

1. **Handshake + SAS agreement** — both sides derive an identical SAS and identical session key
   from independent X25519 keypairs.
2. **Wrong-session isolation** — a different `sessionId` (e.g. an attacker's own QR) produces a
   visibly different SAS, which is the actual FR-03 defense (users would see a mismatch).
3. **End-to-end chunked transfer** — ~500KB payload, real AES-256-GCM per-chunk encryption,
   manifest signing/verification, full SHA-256 integrity check on the reassembled file.
4. **Resume after interruption (FR-07)** — half a transfer, "reconnect," resume plan skips
   already-verified chunks, finishes, and duplicate resubmission is a safe no-op.
5. **Tamper rejection (FR-08)** — a single flipped ciphertext byte is rejected by AEAD auth
   rather than silently decrypting; a valid chunk replayed at the wrong index is also rejected,
   proving the associated-data binding (sessionId+fileId+chunkIndex+manifestVersion) works.
6. **State machine (§7 state model)** — only the documented transitions are legal; e.g.
   `Idle -> Transferring` and `Verifying -> Transferring` are both correctly rejected.

**One real bug was caught and fixed by this process**: the first SAS implementation
concatenated `ourKey + peerKey` on each side, which differ in order, so sender and receiver
computed different SAS values even though the underlying shared secret matched. Fixed by
sorting the two public keys into a canonical order before hashing. This is exactly the kind of
bug that a "looks right" implementation can hide, which is the argument for smoke-testing this
layer instead of only writing it and moving on.

## What is intentionally *not* verified here, and why

- **Compose UI, Hilt graph, Room schema, AndroidManifest** — these need the Android Gradle
  Plugin and `compileSdk` artifacts from Google's Maven, which this network sandbox cannot
  reach. Open the project in Android Studio (`File > Open`, point at this folder) to build,
  run, and use the Compose preview / instrumented test runner.
- **Wi-Fi Direct / LocalOnlyHotspot / BLE adapters** — these are structurally complete (real
  `WifiP2pManager`/`WifiManager`/BLE API surfaces, correct method signatures, TODOs naming the
  exact next call) but the actual radio negotiation only means something on real hardware. Per
  the PRD's own testing strategy (§10), this needs the device-lab matrix (Samsung, Google,
  Xiaomi, Oppo/OnePlus, Vivo), not a container.
- **SAF file/folder access, foreground service, Room migrations** — same story: real Android
  framework classes, but they need a device/emulator to execute.

## Before this goes anywhere near production

The PRD is explicit and I'd repeat it rather than paper over it:

- **"Non-negotiable: do not implement custom cryptography."** `core/crypto` intentionally uses
  only the JDK's built-in AES-GCM and X25519 (`java.security`'s XDH provider) — no bespoke
  primitives. On Android, the same function signatures should be backed by **Android Keystore /
  Google Tink** instead of raw JCE, and the whole crypto module should go through the
  independent security review the PRD requires before public launch.
- The AppModule's Room database comment flags that sensitive fields need SQLCipher or Jetpack
  Security before shipping — not done in this sample.
- TLS 1.3 vs. Noise XX/IK (PRD "Open decisions") is still unresolved; `core/protocol` currently
  does its own AEAD framing over an assumed-authenticated session rather than picking one.

## Suggested next steps, in the PRD's own order

1. Open in Android Studio, resolve the Android/Compose/Hilt dependencies, get `app` running on
   an emulator showing the Home screen.
2. Wire `PairingViewModel` to a real QR renderer/scanner (ZXing is the common choice) and to a
   real BLE/Wi-Fi Direct control channel for exchanging invitations — right now the two sides
   only agree in the smoke test's in-memory simulation.
3. Implement the `WifiDirectTransportLink` TODO against two physical devices; that's the
   PRD's Phase 1 exit criterion ("Two Android devices transfer offline with verified integrity").
4. Add instrumented tests for permissions, SAF, foreground service, rotation/process death, and
   the adversarial cases in §10 (replayed QR, expired invitation, mismatched SAS, malformed
   manifest, path traversal, low disk space).
