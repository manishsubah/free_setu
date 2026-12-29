# Project plan

**Status: approved on 23 December 2026. Phase 0 is done. Phase 1 is done. Phase 2 is done. Phase 3 is done. Phase 4 is done. Phase 5 is done. Phase 6 is done, and tested on a real phone with Android 16. Phase 7 is done. The hard test also passed on a real phone with Android 16. Phase 8 is done. Phase 9: all four steps are built, tested on emulators, and waiting for review. The complete test on the real phone is still missing.**

Goal: send files of any type and size directly between Android phones and Windows/Mac laptops on the same Wi-Fi, securely and in both directions. The project must also teach Kotlin Multiplatform well enough to explain in an interview.

Working rules are in [CLAUDE.md](../CLAUDE.md). The reasons behind the main changes are in [PROMPT_REVIEW.md](PROMPT_REVIEW.md).

## Decisions

The owner approved the recommendations for questions 1 to 3, and chose to test on virtual devices first (question 4).

| # | Question | Recommendation |
|---|---|---|
| 1 | What is the app's final name and package? The app ID cannot change after publishing on Google Play. | **Free Setu**, `com.manishsubah.freesetu`, matching the GitHub repo |
| 2 | Drop Android 8.1 and 9 (raise `minSdk` from 27 to 29)? | Yes. It gives built-in TLS 1.3 and simpler saving. |
| 3 | Remove the unused `server` module? | Yes |
| 4 | Is a real Android phone and a Windows laptop available for testing? | **Virtual devices first**, on the MacBook. Real devices later, at the checkpoints below. |

## 1. Architecture

### How one app runs on several platforms

- **Kotlin Multiplatform** compiles shared Kotlin for each platform: to Android bytecode, to JVM bytecode for Windows and macOS, and to native code for iPhone.
- **Compose Multiplatform** draws the same UI on each. Android uses Jetpack Compose. Desktop and iPhone draw with a graphics library called Skia. This is similar to how Flutter draws its own widgets.
- Each platform has a small launcher that opens the shared `App()`.

| Source set | Contains | Flutter comparison |
|---|---|---|
| `commonMain` | UI, view models, use cases, protocol | Your Dart code in `lib/` |
| `jvmCommonMain` (custom) | TLS sockets shared by Android and desktop | No direct match |
| `androidMain` | NsdManager, foreground service, Android Keystore | Android side of a plugin |
| `jvmMain` | JmDNS, desktop files and window | Desktop side of a plugin |
| `iosMain` | Apple networking, Keychain, file storage, and the document picker | iOS side of a plugin |

### Modules

Each module is created in the phase that first needs it.

| Module | Job |
|---|---|
| `:app:androidApp`, `:app:desktopApp` | Small launchers |
| `:app:shared` | Navigation, and connecting everything together |
| `:feature:devices` | Nearby and paired devices |
| `:feature:pairing` | QR and matching code |
| `:feature:transfer` | Choose, approve and follow transfers |
| `:feature:history` | Past transfers |
| `:feature:settings` | Device name and save folder |
| `:core:domain` | Models, use cases and interfaces. Pure Kotlin. |
| `:core:protocol` | Message format and transfer rules. No sockets. |
| `:core:network` | Discovery, TLS and device identity |
| `:core:storage` | Database, settings and files |
| `:core:designsystem` | Theme, shared UI components and the network permission request |

```mermaid
graph TD
    Launchers[androidApp / desktopApp] --> Shared[app:shared]
    Shared --> Features[feature modules]
    Shared --> Network[core:network]
    Shared --> Storage[core:storage]
    Features --> Domain[core:domain]
    Features --> Design[core:designsystem]
    Network --> Protocol[core:protocol]
    Network --> Domain
    Storage --> Domain
    Protocol --> Domain
```

Features never see the network or storage modules. They use interfaces from `:core:domain`, and `:app:shared` supplies the real implementations. This is dependency inversion, the "D" in SOLID.

### Approaches considered

| Approach | Result |
|---|---|
| **Modules by feature, plus core modules** | **Chosen.** Clear boundaries, testable, and common in industry. |
| One large shared module | Rejected. Faster at first, but nothing enforces the boundaries. |
| Three modules (domain, data, UI) for every feature | Rejected. Too much setup for an app this size. |

## 2. Libraries

These are the latest stable versions on 23 December 2026. Each is checked again, and its compatibility tested, in the phase that adds it.

| Library | Version | Why |
|---|---|---|
| Kotlin / Compose Multiplatform | 2.5.0 / 1.13.0 | Already in the project, and building |
| Android Gradle Plugin | 9.3.1 | Already working. 9.5.3 exists, but upgrade only with a reason and a matching Android Studio. |
| Coroutines | 1.11.0 | Background work, cancellation and streams of state |
| Navigation Compose | 2.10.0 | Shared navigation, widely used. Navigation 3 is newer, but less common in existing apps. |
| Koin | 4.2.2 | Dependency injection that works in common code. Hilt is Android-only. |
| Serialization | 1.13.0 | Typed control messages in JSON, and navigation routes |
| Okio | 3.18.2 | Streaming, files and SHA-256 in common code |
| Room | 3.0.3 | Paired devices and history. Made for KMP. Used with KSP 2.3.16 and bundled SQLite 2.7.1. |
| DataStore | 1.3.0 | Simple settings |
| JmDNS | 3.6.5 | Discovery on desktop |
| Bouncy Castle (`bcpkix`) | 1.87 | Creates the desktop certificate, because Java has no public API for it. Android Keystore does this on Android. |
| QRose | 1.3.1 | Draws QR codes in shared UI |
| CameraX | 1.6.2 | Shows the camera on Android while scanning. Asks for the camera permission; the matching code works without it. |
| ZXing `core` | 3.5.4 | Reads the QR code on the phone. It replaced Google's code scanner, which reported usage statistics to Google. |
| Kermit | 2.2.1 | Shared logging |
| Turbine | 1.2.1 | Tests for `Flow` |

Android and desktop use Java's built-in `SSLSocket`. iOS uses Network.framework. All three run the same pairing and transfer protocol over TLS 1.3.

## 3. Protocol

### Device identity
On first start, each device creates a private key and a self-signed certificate. The key is stored in Android Keystore on Android, the Keychain on iOS, and a protected app data file on desktop. The **SHA-256 of the public key** is the device's real identity. Names and network announcements can be faked, so they are never trusted.

### Local addresses only
The app connects only to private IPv4 addresses (`10.x`, `172.16.x` to `172.31.x`, `192.168.x`) and to the device itself. It closes incoming connections from any other address before the TLS handshake. Networks that give devices public addresses are therefore not supported. See [security-hardening.md](learning/security-hardening.md).

### Known low risk: device tracking
Someone on the same Wi-Fi can connect to a device and read its public key during the TLS handshake. The key stays the same, so they can recognize the device again later. They cannot read, send or receive files with it.

A full fix needs a new connection design. TLS shows the certificate before either side knows whether the other is paired. To hide it, the devices would need a shared secret from pairing, or a certificate that changes and is proven inside the connection. Both change the protocol, so already paired devices would have to pair again. The owner decided on 29 December 2026 to leave this for later.

### Discovery
Each device that can receive announces a service with mDNS (`_freesetu._tcp`): a random name, its port, a format version, a random salt, and an id. The id is a hash of the salt and its key, so a paired device can recognize it, and others on the network cannot follow it.

While its screen for matching codes is open, a device also announces `_freesetu-pair._tcp` with its name, so another device can show it in a list. This stops when the other device starts pairing.

This only helps devices find each other. It never proves who they are.

### Pairing by QR code
Any device can be the **host**, which shows the code. The **guest** scans it and needs a camera, so it is a phone.
1. The host shows a QR code with its address, its full key fingerprint, and a random one-time token that expires after 2 minutes.
2. The guest scans it and opens a TLS 1.3 connection to a separate port. The host opens this port only while the code is shown, and it can only pair.
3. The guest checks that the host's key matches the QR code. If it doesn't, it stops.
4. The guest sends the token. The host checks it and allows it only once.
5. The host shows "Pair with Pixel 10?" and the user confirms.
6. The host saves the guest's key and answers. Then the guest saves the host's key.

### Pairing by matching code
Used for two laptops, or when a phone can't scan. Any device can be host or guest.
1. On the host, the user presses "The other device can't scan" below the QR code. The QR code stops working, so only one way to pair is open. The host opens port 48621, only while its screen for matching codes is open. The guest connects with TLS 1.3 to the host that the user chose from the list, or to an address that the user typed. This connection can only pair.
2. Device A sends a commitment: a hash of its random number and both keys.
3. Device B sends its own random number.
4. A reveals its number, and B checks it against the commitment.
5. Both calculate a 6-digit code from both keys and both numbers.
6. The user checks that the codes match and confirms on **both** devices.

The commitment stops an attacker from trying numbers until the codes match. For the same reason, the first device that starts uses up the attempt, even if it leaves. Bluetooth numeric comparison uses the same idea.

### Transfer
```mermaid
sequenceDiagram
    participant S as Sender
    participant R as Receiver
    S->>R: TLS 1.3, both check saved keys
    S->>R: Hello (protocol version)
    R->>S: Hello
    S->>R: Offer (names, sizes, types)
    Note over R: User accepts or rejects
    R->>S: Accept
    loop Each file
        S->>R: File start
        S->>R: Data chunks
        S->>R: File end + SHA-256
        R->>S: Verified
    end
    S->>R: Complete
```

- Every message starts with its type and length. Lengths over the limit are refused.
- Data is written to a partial file. It becomes the final file only after SHA-256 matches.
- The receiver checks free space before accepting.
- Either side can cancel at any time.

### Resume
1. The sender reconnects with the same transfer ID. Only the same paired device, with an unchanged list of files, is allowed.
2. The receiver reports how many bytes it has for each file.
3. Both hash the part already sent, so the final SHA-256 covers the whole file.
4. Sending continues from that position. If the original file changed, that file starts again.
5. Unfinished transfers expire after 7 days, and their partial files are deleted.

## 4. Screens

| Screen | Shows |
|---|---|
| Devices (home) | Paired and nearby devices, with help when none are found |
| Pair | QR code, scanner or matching code |
| Send | Chosen files, total size, and the receiving device |
| Incoming | Sender, file names, sizes, Accept and Reject |
| Transfer | Progress, speed, time left, Cancel and Resume |
| History | Past transfers, with Open |
| Settings | Device name, save folder and paired devices |

**First time:** open → allow local network → choose a device → pair → send.
**After that:** open → tap a device → choose files → send.

Phones use bottom navigation. Laptops use a side bar and support dragging files into the window.

## 5. Phases

### Where to test

| Setup | Good for | Cannot prove |
|---|---|---|
| Android emulator and Mac | TLS, sending, receiving, progress, cancel, resume and UI | Real Wi-Fi, speed, battery limits |
| Two desktop windows on the Mac | Discovery, matching codes, laptop to laptop | Windows |
| iPhone simulator | Pairing and file transfers with the Mac, including received file checksums | Physical iPhone behavior on separate hardware |

The emulator is behind its own virtual router. It reaches the Mac at `10.0.2.2`. For the Mac to reach the emulator, forward a port first: `adb forward tcp:<port> tcp:<port>`.

**Real device checkpoints:** an Android phone by the end of Phase 6 (discovery) and again in Phase 9 (background transfers). A Windows laptop before Phase 14 (release), and earlier if possible.


Each phase ends with something to run, a learning note, interview questions and an exercise. The owner approves each one before it starts.

### Part A: Prove it works

**Phase 0: Clean foundation**
- Build: apply the decisions above, add `jvmCommonMain`, and create the first core modules.
- Learn: source sets, targets, `expect`/`actual`, Gradle modules, version catalogs.
- Test: the start screen runs on Android and desktop, showing a value from `jvmCommonMain`.

**Phase 1: One file from Android to a laptop over TLS** (your Milestone 1)
- Build, in three reviews: (a) a TLS connection tested on the laptop alone, (b) the phone connecting by typed address, with a key check on both screens, (c) sending one file with a very basic UI. Includes the Android 17 permission, simple safe file names, SHA-256, and a basic Accept/Decline.
- Learn: sockets, TLS, certificates, streaming, coroutines for blocking work.
- Test: send a photo and a file over 4 GB from the Android emulator to the Mac. Memory use stays steady and the hashes match. Repeat with a packaged Mac app.

### Part B: Build it properly

**Phase 2: App structure and design system**
- Build: theme, navigation, dependency injection, and the Devices screen with sample data.
- Learn: composition and recomposition, state hoisting, view models, `StateFlow`, Koin.
- Test: move between screens on both platforms, in light and dark mode.

**Phase 3: Real protocol**
- Build: the full message format, limits, transfer states, choosing several files, and Accept/Reject for all of them together.
- Learn: state machines, sealed types, serialization, test-driven development.
- Test: reject a file and confirm nothing is saved. Tests send broken and oversized messages.

**Phase 4: Device identity and QR pairing**
- Build: saved keys, the paired-device database, QR display and scanning.
- Learn: public keys, mutual TLS, key pinning, Android Keystore, Room.
- Test: pair once, restart both apps, and send without pairing again. An unpaired device is refused.

**Phase 5: Matching code and unpairing**
- Build: 6-digit pairing and removing a device.
- Learn: man-in-the-middle attacks, commitments, secure random numbers.
- Test: a simulated attacker gets a different code. A removed device can't connect.

**Phase 6: Automatic discovery**
- Build, in three steps: (1) the laptop announces itself with JmDNS, (2) the phone finds paired laptops with NsdManager, (3) pairing without typing an address. Announcing on Android and searching on desktop come in Phase 7, when they are needed.
- Learn: mDNS, `callbackFlow`, permissions, interface versus `expect`/`actual`.
- Test: devices appear and disappear by themselves. Refusing the permission shows clear help.

### Part C: Complete the features

**Phase 7: Many files, both directions**
- Build, in four steps: (1) the phone receives, (2) the laptop sends, with Java's built-in file dialog and a search with JmDNS, (3) pair any two devices, (4) many files, large files and both directions at once.
- The phone receives only while the app is open. Phase 9 adds the background.
- Protocol change: while pairing by either way, each device tells the other the port on which it receives.
- Learn: file URIs, MediaStore, storage rules, use cases.
- Test: send 500 small files and one large file each way.

**Phase 8: Progress, speed and cancel**
- Build: smooth progress, speed, time left and clean cancellation.
- Steps: (1) speed, time left and a smooth bar, (2) the question closes when the sender leaves, (3) the receiver can cancel, (4) many small files faster. Steps 3 and 4 change the protocol, so both devices will need the new version.
- Learn: `Flow` operators, structured concurrency, avoiding needless recomposition.
- Test: cancel from each side. No sockets or partial files are left behind.
- **Known issues to fix**, found in Phase 3 and 7: if the sender cancels while the other device is still asking, the question stays open for up to 2 minutes and a new offer gets "busy" (fixed in step 2). Many small files are slow on Android (fixed in step 4).

**Phase 9: Android background transfers**
- **Known issue to fix:** on Android 16, a running transfer stops 6 to 7 seconds after the user leaves the app or the screen turns off. Android blocks the network of apps that are not on the screen. Found on a real phone in Phase 7, see [phase-07.md](learning/phase-07.md).
- **What the user needs:** it must feel like a Bluetooth transfer. After accepting or sending files, the user can minimize the app, use another app or lock the phone, and the transfer goes on.
- Build: a foreground service for sending and receiving, and the Android Share menu. While files are moving, a notification with an icon in the status bar shows:
  - the direction, the other device, the current file and "2 of 5"
  - a progress bar, updated only a few times per second
  - a Cancel button, and a tap that opens the app
  - at the end: finished, partly finished or failed
- Steps: (1) transfers belong to the app and not to a screen, (2) the service, which also keeps the processor awake, (3) the full notification, (4) the Share menu.
- The service has the type `connectedDevice`. The type `dataSync` is limited to 6 hours a day on Android 15 and later, and user-initiated jobs need Android 14.
- The permission to read a picked file ends with the screen that opened the picker, so the service takes it over (found in step 1, solved in step 2).
- Rules: the service starts when the user accepts or sends, while the app is still open, and ends with the transfer. If the user does not allow notifications, the transfer must still finish.
- Decided: the phone receives **new** files only while the app is open. More would need a permanent notification and more battery. It can become a setting later.
- Learn: Android lifecycle, service types, notifications, process death.
- Test, on a real phone and in both directions: during a large transfer, press Home, open another app, and lock the phone for several minutes. Each time it finishes, the hash matches, and the notification is right. Also cancel from the notification, and refuse the notification permission.

**Phase 10: Resume**
- Build: saved transfer state and the resume steps.
- Learn: idempotency, offsets, retries, handling failure.
- Test: turn off Wi-Fi at 50%, force-close the app, resume, and the hash matches.

**Phase 11: History and settings**
- Build: history, device name and desktop save folder.
- Learn: Room queries as `Flow`, database migrations, DataStore.
- Test: history survives a restart, and a new save folder is used.

### Part D: Make it professional

**Phase 12: UI polish**
- Build: animations, drag and drop, phone and laptop layouts, empty and error states, accessibility.
- Learn: animation, adaptive layouts, semantics, Compose performance tools.
- Test: use the whole app with a screen reader, large text, and only a keyboard on desktop.

**Phase 13: Security and reliability review**
- Build: attack tests, long transfers, slow networks and full disks. Fix what they find.
- Learn: threat modelling, path traversal, fuzz testing, profiling.
- Test: every rule in the Security section of `CLAUDE.md` has a test that proves it.

**Phase 14: Release**
- Build: automatic build checks, a signed Android build, Mac and Windows installers, and a README with screenshots.
- Learn: app signing, code shrinking, CI, packaging. Each desktop installer is built on its own system.
- Test: install and use it on a computer that has no development tools.

**Phase 15: Interview preparation**
- Build: one-page architecture summary, a 2-minute project pitch and a question bank from all phases.
- Practice: mock interviews on KMP, Compose, coroutines, security and system design.

**iOS follow-up:** Pair over Bonjour discovery or by address, select files with the document picker, and use the shared transfer protocol while the app is open.

**Later:** Internet transfer.

## 6. Main risks

| Risk | Test early by |
|---|---|
| The network blocks device-to-device traffic | First real-device checkpoint: try home Wi-Fi, a phone hotspot and a guest network |
| macOS or Windows blocks the app | Mac in Phase 1, with a packaged app and not only one run from Gradle. Windows as soon as a laptop is available. |
| TLS with Android Keystore keys fails on some versions | Phase 1: test on Android 10 and Android 17 emulators |
| `jvmCommonMain` conflicts with the Android plugin | Phase 0: prove it before building on it |
| The phone stops long transfers (seen on Android 16 in Phase 7) | Phase 9: locked phone, battery saver, and phones from different makers |
| Resume creates damaged files | Phase 10: interrupt at random points and compare hashes |
| Discovery is unreliable | Phase 6: always keep QR and typed address as a backup |
| Too much structure slows learning | Review after Phase 3, and merge modules that don't help |
