# editsle

Cross-platform Kotlin Multiplatform / Compose Multiplatform tool for reading, inspecting, editing, and dumping Infineon synchronous smart cards (**SLE4442 / SLE5542** and **SLE4428**) on Desktop (Linux, Windows, macOS) and Android (USB Host OTG).

## Supported Cards & Transports

| Card | Main Memory | Protection Memory | PSC (PIN) | Status |
|---|---|---|---|---|
| SLE4442 / SLE5542 | 256 B (`0x00..0xFF`) | 32 bits (`0x00..0x1F`) | 3 bytes, 3-attempt error counter | Full read, safe PIN check, auth, change PIN, write, OTP protect |
| SLE4428 | 1024 B (`0x000..0x3FF`) | 1024 bits (1 bit/byte) | 2 bytes, 8-attempt error counter (`0x03FD..0x03FF`) | Read, auth, write, OTP protect, change PIN (security area guarded) |
| SLE5528 | 1024 B | — | 2 bytes | Disabled pending physical reader framing verification |

- **Desktop**: PC/SC via `javax.smartcardio` (tested with ACS ACR39U; prefers ACS/ACR readers automatically).
- **Android**: Direct USB Host CCID bulk transfers over OTG (`AndroidUsbCcidReader`).
- **Offline / Safe Testing**: Built-in in-memory mock reader (`Settings -> Mock Reader (Safe Test)`) and offline `.bin` dump viewer.

## Features (What It Does)

### 1. Reader & Card Detection
- **Reader Discovery**: Enumerates PC/SC readers on Desktop and USB Host OTG CCID readers on Android, automatically prioritizing ACS/ACR devices.
- **ATR & ISO/IEC 7816-10 Decoding**: Identifies card type from ATR and decodes synchronous card headers.
- **Mock Reader**: Simulates SLE4442 and SLE4428 cards in memory (`ACS ACR39U ICC Reader [Mock]`, default PSC `FF FF FF`) so you can test every workflow without risking physical cards.

### 2. Memory Inspection & Offline Viewer
- **Full Card Read**: Reads main memory (`256 B` on SLE4442/5542, `1024 B` on SLE4428), OTP protection bitmask, and security memory (error counter `EC` and PSC).
- **Offline `.bin` Viewer**: Opens raw `.bin` dumps in read-only mode without requiring a connected reader; card-write/PIN actions are automatically disabled while viewing a file.

### 3. PIN / PSC Authentication & Management
- **Obtain PIN (Read-Only)**: Reads security memory without sending `VERIFY`, consuming **0 attempts** (returns the cleartext PSC when readable/authenticated).
- **Verify PIN**: Checks `EC` before transmitting `VERIFY`, blocks execution when `EC == 0`, requires a two-step confirmation when 1 attempt remains, and re-reads security memory afterward to confirm `EC == 0x07` and cleartext PSC match on SLE4442.
- **Change PIN**: Updates the 3-byte (SLE4442) or 2-byte (SLE4428) PSC after verified authentication.

### 4. Hex / ASCII Memory Editor
- **Interactive Grid**: Displays hex and ASCII side by side with distinct visual states for modified (dirty) bytes, OTP-protected bytes, and locked security addresses (`1021..1023` on SLE4428).
- **Multi-Cell Selection & Bulk Edits**: Select ranges of bytes to replace values or pad regions in bulk.
- **Search & Replace (`Ctrl+F`)**: Search by ASCII text or tokenized hex bytes (e.g., `0xA 0xB` or `AA BB`).

### 5. Differential Writing, OTP Protection & Backups
- **Differential Writes**: Only modified, non-protected bytes are written to the card.
- **Pre-Write Confirmation & Backup**: Displays a byte-level diff before writing and lets you export an untouched pre-modification backup dump.
- **OTP Byte Protection**: Permanently write-protects individual bytes (`protectByte4442` / `protectByte4428`). **This is irreversible in hardware.**

### 6. Import / Export, Logs & Localization
- **Multi-Format Export**: Save dumps as `.bin` (raw binary), `.hex` (Intel HEX), `.json` (structured metadata + memory + protection), or `.txt` (human-readable report).
- **Live Session Log**: Real-time APDU and operation log panel.
- **UI & Languages**: 7 languages (`en`, `es`, `fr`, `ge`, `it`, `pt`, `tr`) and persistent UI scaling.

## Limitations (What It Does NOT Do)

- **No PIN Cracking or Brute-Forcing**: Does not bypass, reset, or brute-force locked cards. Once `EC == 0` in hardware, the card is permanently locked.
- **No Contactless / NFC / T=0 / T=1 Cards**: Supports only synchronous contact smart cards (SLE4442/5542 and SLE4428) over PC/SC or USB CCID — not MIFARE, DESFire, EMV, or microprocessor smart cards.
- **No SLE5528 Support Yet**: Disabled until physical reader framing is verified.
- **Unverified SLE4428 Hardware Paths**: Three SLE4428 ACS pseudo-APDUs (`FF B1 00 00 03`, `FF B2 <page> 00 20`, `FF D0 03 FE 02`) are marked `TODO` pending physical ACR39U verification.
- **No Web / Browser Interface**: Runs natively on Desktop (Linux, Windows, macOS) and Android only.
- **No Commercial Use**: Strictly non-commercial under the [Limited Non-Commercial License](LICENSE).

## Repository Layout

- `:core` — Card drivers (`Sle4442Card`, `Sle4428Card`), ACS pseudo-APDU codec, ATR detector, ISO/IEC 7816-10 decoder, dump codecs (`.bin`, `.hex`, `.json`, `.txt`), session manager, i18n catalog, and mock reader.
- `:reader-desktop` — JVM PC/SC adapter (`javax.smartcardio`).
- `:ui` — Shared Compose Multiplatform UI, memory editor engine (search, multi-cell selection, bulk replace/pad), themes, and dialogs.
- `:desktopApp` — Compose Desktop entrypoint and native packaging (`.deb`, `.exe`, `.msi`, `.dmg`).
- `:androidApp` — Android USB Host OTG app and Storage Access Framework (SAF) file I/O.
- `i18n/` — Localization catalogs (`en`, `es`, `fr`, `ge`, `it`, `pt`, `tr`).
- `docs/PROTOCOL.md` — Memory layout, ACS pseudo-APDU reference, and safety invariants.

## Prerequisites

- **JDK 21** (with `jlink`/`jpackage` if building native desktop installers).
- **Linux**: `pcscd`, `libpcsclite1`, and a CCID driver (`libccid` or `libacsccid`) with `pcscd` running:
  ```bash
  sudo systemctl enable --now pcscd
  ```
  Building `.deb` packages also requires `fakeroot` and `binutils`.
- **Android**: Android SDK (`compileSdk 37`, `minSdk 26`) via `ANDROID_HOME` or `local.properties` (`sdk.dir=...`).

## Quick Start

```bash
git clone https://github.com/Lotverp/editsle.git
cd editsle
```

### Desktop

```bash
./gradlew :desktopApp:run
```

On Windows, use `.\gradlew.bat :desktopApp:run`.

### Android

```bash
./gradlew :androidApp:installDebug
```

Connect a CCID reader via USB OTG and grant the Android USB permission prompt.

### Safe Testing Without Physical Cards

1. Launch the app and enable **Settings -> Mock Reader (Safe Test)**.
2. Select `ACS ACR39U ICC Reader [Mock]`, click **Connect**, then **Read Card**.
3. Default mock PSC is `FF FF FF` (SLE4442). You can test authentication, editing, search/replace (`Ctrl+F`), OTP protection, PIN change, and exports (`.bin`, `.hex`, `.json`, `.txt`) without risking real cards.

## Safety Guarantees

- **No blind `SW1=90` authentication**: SLE4442 authentication always re-reads security memory (`FF B1 00 00 04`) and requires both `EC == 0x07` and cleartext PSC match, eliminating false positives on `00 00 00`.
- **Error-counter lock guard**: `VERIFY` is never transmitted when `EC == 0`. When 1 attempt remains, the UI requires a two-step confirmation with explicit acknowledgement before sending `VERIFY`.
- **Read-only PIN inspection**: `Obtain PIN` reads security memory without sending `VERIFY` and never consumes attempts.
- **Write & security-area protection**: Writes require verified authentication, reject OTP-protected addresses, and block generic writes/protection on SLE4428 addresses `1021..1023` (`0x03FD..0x03FF`).
- **Pre-write backup**: The write confirmation dialog shows byte-level diffs and allows saving a pre-modification backup dump before committing changes.

## Testing

```bash
./gradlew check
```

Runs JVM unit tests across `:core`, `:reader-desktop`, `:ui`, `:desktopApp` and Android Lint on `:androidApp`.

## Building Release Packages

| Target | Command | Output |
|---|---|---|
| Linux `.deb` | `./gradlew :desktopApp:packageReleaseDeb` | `desktopApp/build/compose/binaries/main-release/deb/` |
| Windows `.exe` / `.msi` | `.\gradlew.bat :desktopApp:packageReleaseExe :desktopApp:packageReleaseMsi` | `desktopApp/build/compose/binaries/main-release/{exe,msi}/` |
| macOS `.dmg` | `./gradlew :desktopApp:packageReleaseDmg` | `desktopApp/build/compose/binaries/main-release/dmg/` |
| Android `.apk` | `./gradlew :androidApp:assembleRelease` | `androidApp/build/outputs/apk/release/` |

To sign release Android APKs with your own keystore, set `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` in the environment.

## Credits

`editsle` is a ground-up Kotlin Multiplatform / Compose Multiplatform rewrite inspired by [wikilift/sle-suite-pro](https://github.com/wikilift/sle-suite-pro) by Daniel Giménez. It replaces the original Python implementation with a shared Kotlin core and adds Android USB OTG support, hardened PIN verification, differential writes, search and bulk replace, pre-write backups, and multi-format dumps, while retaining and extending the base `i18n/` localization catalogs.

## License

Limited Non-Commercial License — strictly for non-commercial use. See [LICENSE](LICENSE) for full terms and copyright notices.
