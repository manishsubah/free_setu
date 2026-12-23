# Review of the original prompt

Checked on 23 December 2026 against official documentation and the current project.

**Verdict:** a strong prompt. The goal, the "not in version 1" list, the security rules and the small first milestone are all right. It had 5 technical problems and 6 gaps. All of them are handled in [PLAN.md](PLAN.md).

## Problems to fix

### 1. TLS 1.3 does not work on every Android version the project supports
The project supports Android 8.1 (`minSdk 27`), but Android's built-in TLS 1.3 starts at Android 10 (API 29).

**Fix:** raise `minSdk` to 29. This also allows saving to Downloads without a storage permission. The alternative is to bundle the Conscrypt library, which makes the app larger.
[Source](https://developer.android.com/reference/javax/net/ssl/SSLSocket)

### 2. The obvious foreground service type has a time limit
`dataSync` sounds right, but Android 15 and later limits it to 6 hours in 24. That conflicts with "any size".

**Fix:** use the `connectedDevice` type. Android describes it as being for external devices that need a network connection, among others.
[Time limits](https://developer.android.com/develop/background-work/services/fgs/timeout) · [Service types](https://developer.android.com/develop/background-work/services/fgs/service-types)

### 3. A short matching code is easy to get wrong
A 6-digit code is safe only if an attacker between the devices cannot try many values. Hashing the keys and showing 6 digits is not enough.

**Fix:** one device commits to its random number before seeing the other's, as Bluetooth numeric comparison does. An attacker then gets one guess in a million. The steps are in the plan.

This is a realistic threat. LocalSend, a similar app, had a [vulnerability](https://nvd.nist.gov/vuln/detail/CVE-2025-54792) that let someone on the same network impersonate a device.

### 4. Android and desktop do not share JVM code automatically
Both run on Java APIs, but Kotlin's default setup has no shared source set for "Android + desktop".

**Fix:** add a custom one, named `jvmCommonMain`, for the TLS code. Phase 0 proves it works with the project's Android plugin.
[Source](https://kotlinlang.org/docs/multiplatform/multiplatform-hierarchy.html)

### 5. The first milestone needs trust before pairing exists
TLS needs a way to know the other device's key, but pairing comes later.

**Fix:** in Phase 1 the laptop shows its key fingerprint, and the owner checks it on the phone. QR pairing replaces this in Phase 4.

## Gaps that were filled

| Gap | Decision in the plan |
|---|---|
| macOS also asks for local network permission (macOS 15 and later) | Add the required app description, and test a packaged app early. Apps started from Terminal skip this check, so they can hide the problem. [Source](https://developer.apple.com/documentation/technotes/tn3179-understanding-local-network-privacy) |
| Windows Firewall may block incoming connections | Test on a real Windows laptop in Phase 1. |
| Some Wi-Fi blocks devices from seeing each other (guest, hotel, office) | Explain it in the app, and offer connecting by QR or address. If the Wi-Fi blocks all direct traffic, suggest a phone hotspot. |
| "Resume" was not defined | Keep the partial file, agree on the position, re-check the existing part, then continue. Only the same paired device can resume. |
| Can a phone receive while the app is closed? | Not in version 1. The app must be open, or already transferring. |
| Free to use, but not always free to publish | Without Apple's paid developer membership, Mac users see security warnings. Unsigned Windows apps can also trigger warnings. |

## Suggested changes to scope

- **Remove the `server` module.** Files never go through a server, so it is unused. Git can bring it back later.
- **Add "Share" menu support on Android.** It is small and makes the app much nicer to use. Optional, in Phase 9.
- **Phone to phone and laptop to laptop** work with the same protocol, so they need little extra work.

## What was good and stays

- One small end-to-end milestone first. It tests the riskiest part before the UI exists.
- Direct transfer, both devices verified, approval before saving, SHA-256, and safe file names.
- Streaming in chunks.
- A clear list of what is not in version 1.
- Keeping shared code ready for iPhone without building the iPhone app.
