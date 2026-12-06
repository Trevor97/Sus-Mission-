# Sus Mission Physical BLE QA Checklist

Run this checklist on physical devices before tagging a release.

## 1. Room Capacity Matrix
- [ ] **2 Phones (1 Host + 1 Guest)**: QR join, approval, 30s timer, target confirmation, reveal, awards.
- [ ] **5 Phones (1 Host + 4 Guests)**: Concurrent `CLAIM` relays, emoji reactions (`😱 🫣 👏 😂`), unanimous `ACCESS_REQ` allow, single `ACCESS_REQ` deny.
- [ ] **8 Phones (1 Host + 7 Guests)**: Verify BLE GATT connection stability near the 7–8 peripheral connection ceiling; verify `ROSTER` and `SNAPSHOT` chunk reassembly across all 7 guests.

## 2. Mixed Platform Matrix (Android + iOS Interop)
- [ ] Android Host + iOS Guests: Verify Scan Response `SUS-XXXX` discovery, MTU negotiation, and `control` writes.
- [ ] iOS Host + Android Guests: Verify `CBPeripheralManager` foreground reminder and `direct` / `broadcast` notifications.
- [ ] Cross-platform `CLAIM` seal/open test with X25519 public keys.

## 3. Resilience & Lifecycle Edge Cases
- [ ] **Screen Lock (Host)**: Lock host screen for 2 minutes mid-round; verify `BleHostForegroundService` keeps `HEARTBEAT` alive and guests stay connected.
- [ ] **Walk Out of Range & Reconnect**: Walk a guest out of Bluetooth range until the `"Out of range"` banner appears (> 8.5s without heartbeat), walk back into range, and verify automatic `sessionToken` reconnect + full `SNAPSHOT` resync.
- [ ] **Host Drop**: Force-close or airplane-mode the host briefly; verify guests transition to `PAUSED_HOST_DROP` and resume upon host return.
- [ ] **Permission Denial**: Deny Camera permission and confirm 4-letter code scan fallback joins smoothly; deny BLE permissions and confirm friendly prompt + Demo Mode fallback.
