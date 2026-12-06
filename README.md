# Sus Mission

An offline-first, proximity-based multiplayer party game for up to **8 players** in one room over **Bluetooth Low Energy (BLE)**—with zero backend, zero accounts, and end-to-end encrypted mission privacy.

Open source under the [MIT License](LICENSE).

## Core Concept

Everyone hangs out or plays party games while secretly carrying 3 missions to get another player to say or do something harmlessly specific (e.g., *"Get Alex to say 'pineapple' out loud."*). Because everyone has missions, every compliment and high five is suspicious.

### Privacy & Anti-Cheat Guarantees
- **Zero-Knowledge Hub**: Mission text is generated locally on each player's own phone when the game starts. The host never sees anyone else's mission text until the end-of-night reveal.
- **E2E Sealed Target Confirmations**: In `Target confirms` mode (default), mission claims are encrypted directly to the target's X25519 public key (`CryptoBox`) and relayed through the host as opaque ciphertext.
- **Unanimous Host Room Access**: After starting, the host lands on their own player dashboard with the leaderboard and activity feed hidden. Opening the **Game Room** broadcasts `ACCESS_REQ` to every player; a single **Deny** blocks access and reveals who blocked it. Leaving immediately re-locks the room.

---

## Building & Running

### Android (Native Kotlin + Jetpack Compose)
- **Requirements**: Android Studio / JDK 17+, Android SDK 36 (`minSdk = 24`).
- **Build & Test**:
  ```bash
  gradle :app:assembleDebug
  gradle :app:testDebugUnitTest
  ```
- **Single-Device Demo Mode**: Launch the app and tap **Demo Host** or **Demo Guest** to play through the full multiplayer flow on one phone or emulator over `LoopbackTransport` with simulated bots.

### Cross-Platform / iOS Interoperability
Cross-platform clients (e.g. Flutter with `flutter_blue_plus` + `CBPeripheralManager`, or native Swift `CoreBluetooth`) can interoperate directly with Android rooms by implementing the wire specification in [`docs/PROTOCOL.md`](docs/PROTOCOL.md):
- **iOS Build Notes**: Declare `NSBluetoothAlwaysUsageDescription` and `NSCameraUsageDescription` in `Info.plist`.
- **iOS Background Restrictions**: iOS suspends BLE peripheral advertising (`CBPeripheralManager`) and throttles central GATT notifications when an app moves to the background. iOS users—especially if hosting—must keep the app open in the foreground (`wakelock` / `isIdleTimerDisabled = true`).
- **Android Background Stability**: Android hosts run `BleHostForegroundService` (`foregroundServiceType="connectedDevice"`) and `FLAG_KEEP_SCREEN_ON` during active sessions.

---

## Known BLE Limits & Hardware Notes
- **Connection Ceiling (7–8 Players)**: Consumer Android and iOS BLE controllers typically support **7–8 simultaneous active GATT connections**. Rooms cap at 8 players (1 Host + up to 7 Guests).
- **MTU & Chunking**: Android requests `MTU = 517`, while iOS negotiates up to `185–512` bytes. `ChunkCodec` splits payloads into 9-byte framed chunks sized to `mtu - 3 - 9` and reassembles them automatically.
- **Physical Testing**: See [`docs/BLE_TEST_CHECKLIST.md`](docs/BLE_TEST_CHECKLIST.md) for the multi-device QA matrix.
