<div align="center">

<img src="desktopApp/src/main/resources/assets/logo.png" alt="Editsle Logo" width="84" />

# Editsle

**Free, open-source, cross-platform smart card manager for reading, inspecting, editing, diffing, and cloning synchronous contact cards (`SLE4442 / SLE5542` and `SLE4428`) on Desktop and Android USB OTG.**

[![Latest Release](https://img.shields.io/github/v/release/Lotverp/editsle?style=flat-square&color=2563EB)](https://github.com/Lotverp/editsle/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Lotverp/editsle/total?style=flat-square&color=16A34A)](https://github.com/Lotverp/editsle/releases)
[![CI](https://img.shields.io/github/actions/workflow/status/Lotverp/editsle/ci.yml?branch=main&style=flat-square&label=CI)](https://github.com/Lotverp/editsle/actions/workflows/ci.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg?style=flat-square)](LICENSE)
[![Platforms](https://img.shields.io/badge/Platforms-Linux%20%7C%20Windows%20%7C%20macOS%20%7C%20Android-475569?style=flat-square)](#download)

[Download](#download) • [Why Editsle?](#why-editsle) • [Supported Hardware](#supported-cards--readers) • [Features](#features) • [Safety](#safety-guarantees) • [Contributing](#contributing)

</div>

![Editsle Preview](docs/preview.png)

### Closer Look

<table>
  <tr>
    <td width="63%" valign="top">
      <img src="docs/preview-editor.png" alt="Hex & ASCII Memory Editor with Color States" />
      <p align="center"><sub>16-column HEX + ASCII editor, multi-select search/replace, and 4-state byte color legend</sub></p>
    </td>
    <td width="37%" valign="top">
      <img src="docs/preview-panels.png" alt="Saved Passwords & PSC Authentication" />
      <p align="center"><sub>Saved Passwords database with one-click Use + safe PSC authentication &amp; Read-Only PIN check</sub></p>
    </td>
  </tr>
</table>

---

## Download

Pre-built installers and APKs are published automatically on [GitHub Releases](https://github.com/Lotverp/editsle/releases/latest):

| Platform | Package | Transport | Notes |
|---|---|---|---|
| **Linux** | `.deb` | PC/SC (`pcscd` + `libccid` / `libacsccid`) | Built with `java.smartcardio` bundled |
| **Windows** | `.exe` / `.msi` | PC/SC (WinSCard) | Per-user installer with Start Menu shortcut |
| **macOS** | `.dmg` | PC/SC (CryptoTokenKit / PC/SC) | Native desktop bundle |
| **Android** | `.apk` (`standard` / `fdroid`) | Direct USB Host OTG CCID | Android 8.0+ (API 26+); `fdroid` flavor has no `INTERNET` permission |

> If you find Editsle useful, consider leaving a **Star** on GitHub so more smart card tinkerers, Linux users, and Android OTG users can discover it!

---

## Why Editsle?

Most utilities for synchronous 2-wire / 3-wire smart cards (`SLE4442`, `SLE5542`, `SLE4428`) are closed-source, Windows-only, or CLI-only scripts. Editsle provides:

- **One modern UI everywhere**: Shared Kotlin Multiplatform & Compose Multiplatform interface for Desktop and Android USB OTG (adaptive mobile navigation).
- **Hardware safety first**: Never sends `VERIFY` when the error counter (`EC == 0`), requires a two-step warning on the final attempt (`EC == 1`), verifies cleartext PSC + `EC` rather than trusting `SW1=90`, and offers read-only **Obtain PIN** inspection (`0` attempts consumed).
- **Fast visual workflows**: Color-coded 16-column HEX + ASCII grid, search & bulk replace, byte-level **Diff** viewer, **Write from File** cloning with pre-write backup, and a local **Saved Passwords** database.
- **100% Free & Open Source (GPL-3.0)**: No telemetry, no ads, and an offline `fdroid` Android build without network permissions.

---

## Supported Cards & Readers

### Smart Card Chips

| Card | Main Memory | Protection Memory | PSC (PIN) | Status |
|---|---|---|---|---|
| **SLE4442 / SLE5542** | 256 B (`0x00..0xFF`) | 32 bits (`0x00..0x1F`) | 3 bytes, 3-attempt error counter | Full read, safe PIN check, auth, change PIN, write, write from file, OTP protect |
| **SLE4428** | 1024 B (`0x000..0x3FF`) | 1024 bits (1 bit/byte) | 2 bytes, 8-attempt error counter (`0x03FD..0x03FF`) | Read, auth, write, write from file, OTP protect, change PIN (security area guarded) |
| **SLE5528** | 1024 B | — | 2 bytes | Disabled pending physical reader framing verification |

### Readers & Transports

| Transport | Tested / Targeted Hardware | Behavior |
|---|---|---|
| **Desktop (`PC/SC` via `javax.smartcardio`)** | **ACS ACR39U**, **ACS ACR38U**, standard PC/SC CCID readers | Prioritizes ACS/ACR readers automatically, shows clean model names, and recovers on card swaps (`SCARD_W_REMOVED_CARD`). |
| **Android (`USB Host OTG` CCID)** | USB Smart Card CCID class (`0x0B`) & ACS (`VID 0x072F` / `1839`) | Direct bulk CCID transfers (`AndroidUsbCcidReader`) without root or external driver apps. |

Tested Editsle with another reader? Please submit a 30-second [Tested Reader Report](https://github.com/Lotverp/editsle/issues/new?template=reader_compatibility.yml) so it can be documented here.

---

## Features

### 1. Reader & Dynamic Chip Detection
- **Reader Discovery**: Enumerates PC/SC readers on Desktop and USB Host OTG CCID readers on Android, automatically prioritizing ACS/ACR devices.
- **Dynamic Chip Display & Override**: Shows `—` until a tag is inserted/read, then displays the detected chip (`SLE4442`, `SLE4428`, etc.) or lets you override manually (`Auto` or explicit chip type).
- **Card-Swap Recovery**: Automatically reconnects on `SCARD_W_REMOVED_CARD` when swapping cards and pressing **Read**.

### 2. Saved Passwords Database
- **Quick Password Management**: Store named password entries with chip type and last-used date (`today` / `dd/MM`).
- **One-Click `Use`**: Loads the saved password into the PSC fields and immediately authenticates the connected card.
- **Mask/Reveal, Edit & Two-Step Delete**: Toggle visibility with the eye icon, edit label/chip/password with the pencil icon, or remove entries with the red trash icon and two-step confirmation.

### 3. Hex / ASCII Memory Editor & Color Coding
- **16-Column HEX + ASCII Grid** with clear visual states:
  - **Gray**: Protectable area (`0x00–0x1F` on 2-wire cards) still writable (protection bit = `1`).
  - **Red**: Permanently locked OTP bytes (`protection bit = 0`) or hardware security area.
  - **Light blue**: Selected bytes (synced bidirectionally with **Address** and **Length** inputs).
  - **Green**: Locally modified bytes pending write.
- **Range Read & Write**: Read or write specific `Address` + `Length` ranges (supports `0x20` hex or decimal) or full memory.
- **Search & Bulk Replace (`Ctrl+F`)**: Find ASCII strings or flexible hex sequences (`0xA 0xB`, `AA BB`), toggle **Multi-Select** (or click/drag/`Shift+Click`), and apply bulk ASCII/HEX **Replace** or **Fill All** with optional padding (`No Pad`, `0x00`, `Space`, `0xFF`).

### 4. Write from File (Bulk Apply / Clone)
- Apply any imported dump (`.bin`, `.hex`, `.json`, `.txt`) onto an authenticated target card in one operation via **Write file**.
- **Write Scopes**:
  - **All writable**: Writes all differing bytes across memory while automatically skipping OTP-locked bytes and the hardware security area.
  - **Data only (`0x20–0xFF`)**: Leaves the protectable `0x00–0x1F` header untouched and updates only the 224 data bytes.
- **Pre-Flight Summary & Safety**: Displays exact `Bytes to write`, `Skipped (locked / excluded)`, and `Already identical` counts, supports **Pre-Write Backup** export, and lets you either **Stage in Grid** or **Write to Card** immediately.

### 5. Byte-Level Diff (`Diff` Tab)
- Compare any two files (`.bin`, `.hex`, `.json`, `.txt`) or the currently loaded card memory side by side in MCT-style HEX + ASCII rows.
- Displays `Changed` / `Identical` byte counters, size mismatch indicators, and an **Only differences** filter.

### 6. Protection & Security Tabs
- **Protection**: Inspect the 32-bit (SLE4442) or 1024-bit (SLE4428) OTP protection map and permanently lock selected bytes (with explicit confirmation).
- **Security**: Inspect ATR, ISO/IEC 7816-10 header fields, manufacturer/IC/DIR info, and security memory state.

### 7. PSC Authentication & Session Log
- **Split PSC Inputs**: Individual `Byte 1 / Byte 2 / Byte 3` inputs (2 bytes for SLE4428) and real-time remaining-attempts indicator (`—/3` before card read, `3/3` after).
- **Authenticated State**: Displays a green **✓ Authenticated** badge once unlocked so you don't need to re-enter the PIN for subsequent writes, while keeping **Change PSC** and **Save to vault** available.
- **Obtain PIN (Read-Only)**: Reads security memory without transmitting `VERIFY` (consumes **0 attempts**).
- **Live & Persistent Logging**: Real-time log panel + file log (`~/.config/editsle/logs/editsle.log` on Linux).

### 8. Multi-Format Import / Export & Customization
- **Import & Export**: Supports `.bin` (raw binary), `.hex` (Intel HEX), `.json` (structured metadata + memory + protection), and `.txt` (human-readable report + hex dump).
- **Themes & Languages**: Instant **Light / Dark** toggle (Sun/Moon icon), 7 languages (`en`, `es`, `fr`, `ge`, `it`, `pt`, `tr`), and UI scaling (`100%`, `115%`, `130%` or `Ctrl+Wheel` / `Ctrl+0`).

---

## Safety Guarantees

- **No blind `SW1=90` authentication**: SLE4442 authentication always re-reads security memory (`FF B1 00 00 04`) and requires both `EC == 0x07` and cleartext PSC match, eliminating false positives on `00 00 00`.
- **Error-counter lock guard**: `VERIFY` is never transmitted when `EC == 0`. When 1 attempt remains, the UI requires a two-step confirmation with explicit acknowledgement before sending `VERIFY`.
- **Read-only PIN inspection**: `Obtain PIN` reads security memory without sending `VERIFY` and never consumes attempts.
- **Write & security-area protection**: Writes require verified authentication, reject OTP-protected addresses, and block generic writes/protection on SLE4428 addresses `1021..1023` (`0x03FD..0x03FF`).
- **Pre-write backup**: Both manual differential writes and **Write from File** show exact byte summaries and allow saving a pre-modification backup dump before committing changes.

---

## Limitations

- **No PIN Cracking or Brute-Forcing**: Does not bypass, reset, or brute-force locked cards. Once `EC == 0` in hardware, the card is permanently locked.
- **No Contactless / NFC / T=0 / T=1 Microprocessor Cards**: Supports only synchronous contact smart cards (`SLE4442/5542` and `SLE4428`) over PC/SC or USB CCID — not MIFARE, DESFire, EMV, or T=1 processor cards.
- **No Hardware Bypass of OTP Bytes**: Bytes whose hardware protection bit is already `0` cannot be overwritten when cloning or writing from a file.
- **No SLE5528 Support Yet**: Disabled until physical reader framing is verified.
- **Unverified SLE4428 Hardware Paths**: Three SLE4428 ACS pseudo-APDUs (`FF B1 00 00 03`, `FF B2 <page> 00 20`, `FF D0 03 FE 02`) are marked `TODO` pending physical ACR39U verification.

---

## Repository Layout

- `:core` — Card drivers (`Sle4442Card`, `Sle4428Card`), ACS pseudo-APDU codec, ATR detector, ISO/IEC 7816-10 decoder, dump & diff codecs (`.bin`, `.hex`, `.json`, `.txt`), session manager, i18n catalog, and mock test driver.
- `:reader-desktop` — JVM PC/SC adapter (`javax.smartcardio`).
- `:ui` — Shared Compose Multiplatform UI, memory editor engine (search, multi-cell selection, bulk replace/pad, dump-apply planning), saved passwords database, themes, and dialogs.
- `:desktopApp` — Compose Desktop entrypoint and native packaging (`.deb`, `.exe`, `.msi`, `.dmg`).
- `:androidApp` — Android USB Host OTG app (`standard` & `fdroid` flavors) and Storage Access Framework (SAF) file I/O.
- `i18n/` — Localization catalogs (`en`, `es`, `fr`, `ge`, `it`, `pt`, `tr`).
- `docs/` — Protocol documentation ([PROTOCOL.md](docs/PROTOCOL.md)), UI preview ([preview.png](docs/preview.png)), and social banner ([social-preview.png](docs/social-preview.png)).
- `fastlane/` — F-Droid / Fastlane Android store metadata.

---

## Build from Source

### Prerequisites

- **JDK 21** (with `jlink`/`jpackage` if building native desktop installers).
- **Linux**: `pcscd`, `libpcsclite1`, and a CCID driver (`libccid` or `libacsccid`) with `pcscd` running:
  ```bash
  sudo systemctl enable --now pcscd
  ```
  Building `.deb` packages also requires `fakeroot` and `binutils`.
- **Android**: Android SDK (`compileSdk 37`, `minSdk 26`) via `ANDROID_HOME` or `local.properties` (`sdk.dir=...`).

### Quick Start

```bash
git clone https://github.com/Lotverp/editsle.git
cd editsle
```

#### Desktop

```bash
./gradlew :desktopApp:run
```

On Windows, use `.\gradlew.bat :desktopApp:run`.

#### Android

```bash
./gradlew :androidApp:installStandardDebug
```

Connect a CCID reader via USB OTG and grant the Android USB permission prompt.

### Testing

```bash
./gradlew check
```

Runs unit and integration tests across `:core`, `:reader-desktop`, `:ui`, `:desktopApp` and Android Lint on `:androidApp`.

### Building Release Packages

| Target | Command | Output |
|---|---|---|
| Linux `.deb` | `./gradlew :desktopApp:packageReleaseDeb` | `desktopApp/build/compose/binaries/main-release/deb/` |
| Windows `.exe` / `.msi` | `.\gradlew.bat :desktopApp:packageReleaseExe :desktopApp:packageReleaseMsi` | `desktopApp/build/compose/binaries/main-release/{exe,msi}/` |
| macOS `.dmg` | `./gradlew :desktopApp:packageReleaseDmg` | `desktopApp/build/compose/binaries/main-release/dmg/` |
| Android `.apk` | `./gradlew :androidApp:assembleStandardRelease` | `androidApp/build/outputs/apk/standard/release/` |
| Android F-Droid `.apk` | `./gradlew :androidApp:assembleFdroidRelease` | `androidApp/build/outputs/apk/fdroid/release/` |

To sign release Android APKs with your own keystore, set `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` in the environment.

---

## Contributing

Contributions are warmly welcome! See [CONTRIBUTING.md](CONTRIBUTING.md) for how to:
- Report a tested PC/SC or Android USB OTG reader
- Add or improve UI translations in [`i18n/`](i18n/)
- Submit bug fixes or pull requests

---

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
