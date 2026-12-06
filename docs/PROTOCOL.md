# Sus Mission Cross-Platform BLE Protocol Specification

This document defines the wire protocol implemented by the native Android app so iOS (`CoreBluetooth`) and Flutter (`flutter_blue_plus` / `CBPeripheralManager`) clients can interoperate seamlessly.

## 1. GATT Service & Characteristics

- **Primary Service UUID**: `7a9c0001-5f4b-4c6e-9c8a-2026505a1551`
- **Advertised Local Name**: `SUS-<ROOM_CODE>` (e.g. `SUS-KQXP`) placed in the Scan Response when advertising so the 128-bit Service UUID fits in the primary 31-byte BLE advertising packet.

| Characteristic | UUID | Properties | Direction |
|---|---|---|---|
| `control` | `7a9c0002-5f4b-4c6e-9c8a-2026505a1551` | Write, Write Without Response | Guest -> Host |
| `broadcast` | `7a9c0003-5f4b-4c6e-9c8a-2026505a1551` | Notify (+ CCCD `0x2902`) | Host -> All Guests |
| `direct` | `7a9c0004-5f4b-4c6e-9c8a-2026505a1551` | Notify (+ CCCD `0x2902`) | Host -> Single Guest |

### QR Join Payload
QR codes encode compact UTF-8 JSON:
```json
{
  "roomCode": "KQXP",
  "serviceUuid": "7a9c0001-5f4b-4c6e-9c8a-2026505a1551",
  "hostPublicKey": "<base64-32-byte-x25519-pub>"
}
```

---

## 2. MTU Negotiation, Chunking & ACK Framing

1. Guests call `requestMtu(517)` immediately upon GATT connection (iOS negotiates automatically via `maximumWriteValueLength`).
2. Effective max chunk payload = `max(11, (mtu - 3) - 9)`.
3. Every GATT write/notification carries a **9-byte big-endian binary header**:

```text
Byte 0       : frameType (0x01 = DATA, 0x02 = ACK)
Bytes 1..4   : messageId (Int32 big-endian)
Bytes 5..6   : chunkIndex (UInt16 big-endian, 0-indexed)
Bytes 7..8   : totalChunks (UInt16 big-endian)
Bytes 9..N   : UTF-8 JSON slice of ProtocolEnvelope
```

Reassemblers buffer chunks keyed by `(senderId, messageId)` until all `totalChunks` arrive, then parse the `ProtocolEnvelope`. Senders retry unacknowledged writes up to 3 times before signaling `OutOfRangeChanged(true)`.

---

## 3. Envelope & Message Types (19 Types)

```json
{
  "type": "CLAIM",
  "seq": 42,
  "senderId": "p_1a2b3c4d",
  "targetId": "p_9e8f7a6b",
  "payload": "<escaped-json-string>"
}
```

| Type | Sender | Payload Highlights |
|---|---|---|
| `JOIN_REQ` | Guest | `{roomCode, playerName, publicKey, sessionToken?}` |
| `JOIN_OK` | Host (direct) | `{assignedPlayerId, sessionToken, hostTimeMs, themeId, timerOption, confirmationMode, showList, roomCode}` |
| `JOIN_NO` | Host (direct) | `{reason}` |
| `ROSTER` | Host (broadcast) | `{players: [...], locked}` |
| `START` | Host (broadcast) | `{startHostTimeMs, themeId, timerOption, confirmationMode, showList, players}` |
| `MISSION_DONE` | Both | `{playerId, playerName, slot, pointsDelta, elapsedMs, eventId, hostTimeMs}` |
| `MISSION_FAIL` | Both | `{playerId, playerName, slot, isTimeout, roastMessage, eventId, hostTimeMs}` |
| `CLAIM` | Player -> Host -> Target | `{claimId, senderId, targetId, slot, sealedPayload}` |
| `CONFIRM` | Target -> Host -> Sender | `{claimId, senderId, targetId, approved, slot, elapsedMs}` |
| `REACT` | Player -> Host -> All | `{eventId, fromPlayerId, fromPlayerName, targetActorId, emoji}` |
| `ACCESS_REQ` | Host (broadcast) | `{requestId, hostId}` |
| `ACCESS_ANS` | Guest -> Host | `{requestId, playerId, playerName, allow}` |
| `LIST_TOGGLE` | Host (broadcast) | `{showList}` |
| `SCORES` | Host (broadcast) | `{players, latestEvent?, accessState?, deniedByName?}` |
| `END` | Host (broadcast) | `{hostTimeMs}` |
| `RESULTS_UPLOAD` | Guest -> Host | `{playerId, playerName, missions: [{slot, text, targetName, status, elapsedMs?}]}` |
| `REVEAL_NEXT` | Host (broadcast) | `{revealIndex, revealedResults, finishedAll}` |
| `HEARTBEAT` | Host (broadcast, 3s) | `{hostTimeMs, phase}` |
| `SNAPSHOT` | Host (direct on reconnect) | Full authoritative room state (`players`, `events`, `phase`, `accessState`, `revealIndex`, `hostTimeMs`) |

---

## 4. End-to-End Sealed-Box Cryptography

- Each player generates an ephemeral **RFC 7748 X25519** 32-byte keypair on join and publishes `publicKey` in `JOIN_REQ` / `ROSTER`.
- `CLAIM` secret payloads (`{claimId, senderName, missionSlot, missionText}`) are sealed with an ephemeral X25519 keypair:
  - `shared = X25519(ephemeralPriv, recipientPub)`
  - `key = SHA-256("SUS_MISSION_SEAL_V1" || shared || ephemeralPub || recipientPub)`
  - `cipher = AES-256-GCM(key, iv=12B, aad=ephemeralPub || recipientPub, plaintext)`
  - Wire format (Base64): `ephemeralPub (32B) || iv (12B) || ciphertext + 16B tag`.
- The host inspects only `targetId` and forwards `CLAIM` on `direct` without holding any key capable of decrypting `sealedPayload`.

---

## 5. Clock Sync & Resilience

- On `JOIN_OK`, `HEARTBEAT`, and `SNAPSHOT`, guests compute `clockOffsetMs = hostTimeMs - localSystemTimeMs`.
- Cumulative deadlines (`1x`, `2x`, `3x` timer duration from `startHostTimeMs`) are evaluated against `localTime + clockOffsetMs`.
- Missing heartbeats for `> 8.5s` displays the **Out of range** banner; dropping from GATT triggers auto-reconnect with the stored `sessionToken`, prompting the host to respond with `SNAPSHOT`.
