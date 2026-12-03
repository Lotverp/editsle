# Synchronous Smart Card Protocol Reference

Technical reference for the card detection rules, memory layouts, ACS PC/SC pseudo-APDUs (`CLA = 0xFF`), and safety invariants implemented in `:core`.

## 1. ATR Detection (`AtrDetector`)

1. `3B 04 A2 13 ...` or raw 4-byte `A2 13 10 91` -> `SLE4442`
2. `3B 04 92 23 ...` or raw 4-byte `92 23 10 91` -> `SLE4428`
3. Length >= 6 and `atr[size - 5] == 0xA2` -> `SLE5542`
4. Length >= 6 and `atr[size - 5] == 0x28` -> `SLE5528` (currently blocked in `CardFactory`)
5. Otherwise -> `UNKNOWN`

## 2. Memory Layouts

### SLE4442 / SLE5542 (2-wire bus)

- **Main memory**: 256 bytes (`0x00..0xFF`), 16 pages x 16 bytes.
- **Protection memory**: 4 bytes (32 bits, LSB-first per byte) covering addresses `0x00..0x1F`. Bit `1` = writable, bit `0` = permanently write-protected (OTP).
- **Security memory**: 4 bytes (`SM[0]` = 3-bit error counter `0x07 -> 0x03 -> 0x01 -> 0x00`; `SM[1..3]` = 3-byte PSC, masked as `00 00 00` when unauthenticated).

### SLE4428 (3-wire bus)

- **Main memory**: 1024 bytes (`0x000..0x3FF`), 64 pages x 16 bytes.
- **Protection memory**: 128 bytes (1024 bits, LSB-first per byte), 1 bit per memory byte. Bit `1` = writable, bit `0` = permanently write-protected (OTP).
- **Security area**: Address `1021` (`0x03FD`) = 8-bit error counter (`0xFF` = 8 attempts down to `0x00` = locked); addresses `1022..1023` (`0x03FE..0x03FF`) = 2-byte PSC (masked as `00 00` when unauthenticated).

## 3. ACS Pseudo-APDU Table (`AcsApduCodec`)

### SLE4442 / SLE5542

| Operation | APDU (Hex) | Notes |
|---|---|---|
| Select card type | `FF A4 00 00 01 06` | Profile `0x06` = SLE4432/4442 |
| Read main memory | `FF B0 00 <addr> <len>` | `addr: 0..255`, chunked up to 240 B |
| Read security memory | `FF B1 00 00 04` | Returns `[EC, P1, P2, P3] 90 00` |
| Read protection memory | `FF B2 00 00 04` | Returns `[PM0..PM3] 90 00` |
| Verify PSC | `FF 20 00 00 03 <P1> <P2> <P3>` | Reader firmware may return `90 07`, `[07] 90 00`, `90 <EC>`, or `63 Cx` |
| Write main memory | `FF D0 00 <addr> <len> <data...>` | Chunked up to 16 B; requires auth |
| Protect byte (OTP) | `FF D1 00 <addr> 01 <currentByte>` | Compare-and-protect (`addr: 0..31`); irreversible |
| Change PSC | `FF D2 00 01 03 <P1> <P2> <P3>` | Updates `SM[1..3]`; requires auth |

### SLE4428

| Operation | APDU (Hex) | Notes |
|---|---|---|
| Select card type | `FF A4 00 00 01 05` | Profile `0x05` = SLE4418/4428 |
| Read main memory | `FF B0 <hi> <lo> <len>` | `addr: 0..1023`, chunked up to 128 B |
| Read error counter | `FF B1 00 00 03` | `TODO`: verify exact ACR39U firmware support |
| Read protection page | `FF B2 <page> 00 20` | `page: 0..3` (32 B each); `TODO`: verify `P1/P2` on ACR39U |
| Verify PSC | `FF 20 00 00 02 <P1> <P2>` | Resets 8-bit EC to `0xFF` on match |
| Write main memory | `FF D0 <hi> <lo> <len> <data...>` | Chunked up to 16 B; blocks `1021..1023` |
| Protect range (OTP) | `FF D1 <hi> <lo> <len> <currentData...>` | Compare-and-protect, max 16 B/chunk; blocks `1021..1023` |
| Change PSC | `FF D0 03 FE 02 <P1> <P2>` | `TODO`: verify `FF D0 03 FE 02` vs `FF D2` on ACR39U |

## 4. Safety Invariants

1. **Mandatory pre-check and post-check on `VERIFY`**: Before sending `FF 20`, the driver reads the error counter and aborts with `CardException.CardLocked` if `EC == 0`. After `FF 20` on SLE4442, the driver always re-reads `FF B1 00 00 04` and only marks the session authenticated when `EC == 0x07` and `SM[1..3]` matches the submitted PSC.
2. **Core-level authentication enforcement**: `writeBytes`, `writePage`, `writeChanges`, `protectBytes`, and `changePsc` reject unauthenticated calls in `:core` regardless of UI state.
3. **Explicit confirmation for OTP protection**: `protectBytes` throws `CardException.ConfirmationRequired` unless `confirmed == true`.
4. **SLE4428 security area isolation**: Generic writes and bit protection reject addresses `1021..1023` (`CardException.SecurityAreaProtected`).
5. **Differential writes**: `writeChanges` computes changed byte offsets against the card snapshot, verifies none are protected, and transmits only contiguous modified chunks (max 16 B per APDU).
