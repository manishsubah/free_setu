# Phase 1: One file from Android to a laptop over TLS

| Step | Status |
|---|---|
| 1. TLS connection, tested on the Mac | Built, waiting for review |
| 2. The emulator connects to the Mac | Built, waiting for review |
| 3. Send one file | Built, waiting for review |

# Step 1: The TLS connection

**What it does:** two devices open an encrypted connection, and each proves who it is. If either key is not the expected one, no app data is exchanged.

There is no new screen yet. This step is tested with automated tests.

## Read the code in this order

All paths are inside `core/`. The package folders are left out to keep this short.

1. `domain/.../KeyFingerprint.kt`: a device's identity, as a checked value
2. `network/src/jvmCommonMain/.../DeviceIdentity.kt`: private key + certificate
3. `network/src/jvmMain/.../SelfSignedIdentity.kt`: creates them on desktop
4. `network/src/jvmCommonMain/.../TrustedPeersManager.kt`: **the most important file.** It decides who is trusted.
5. `.../DeviceKeyManager.kt`: shows our own certificate
6. `.../TlsHandshaker.kt`: turns a plain socket into a secure one
7. `.../BlockingIo.kt`: makes blocking sockets work with coroutine cancellation
8. `.../TlsClient.kt` and `.../TlsServer.kt`: connect and listen
9. `network/src/jvmCommonTest/.../TlsConnectionTest.kt`: normal use, attacks and failures

## New terms

| Term | Meaning |
|---|---|
| **Socket** | One end of a network connection. You read bytes from it and write bytes to it. |
| **Port** | A number that says which program on a computer should get the connection |
| **TLS** | Encrypts a connection, detects changes, and proves identity. HTTPS uses it. |
| **Handshake** | The first messages, where both sides agree on keys and prove who they are |
| **Private / public key** | The private key stays secret and signs things. Anyone can use the public key to check the signature. |
| **Certificate** | A file that carries a public key and is signed |
| **Self-signed** | Signed by its own key, not by a well-known authority |
| **Mutual TLS** | Both sides show a certificate. Websites usually show only the server's. |
| **Key pinning** | Trusting one exact key, instead of anyone an authority has approved |
| **Fingerprint** | A SHA-256 hash of the public key: short, and practically unique |

## How it works

```mermaid
sequenceDiagram
    participant P as Phone (client)
    participant L as Laptop (server)
    P->>L: Open TCP connection
    P->>L: Hello, TLS 1.3 only
    L->>P: Certificate + proof of private key + request for yours
    Note over P: Is this the exact key I trust?
    P->>L: Certificate + proof of private key
    Note over L: Is this the exact key I trust?
    P->>L: Encrypted data
    L->>P: Encrypted data
```

**Why no certificate authority?** Authorities confirm website names. Your laptop has no public name, so pairing will save its exact key instead.

**Can someone copy the certificate?** Yes, it is public. But TLS also asks for a signature made with the private key, which they don't have. The test `copyingACertificateWithoutItsPrivateKeyDoesNotWork` proves it.

**In Flutter terms:** this is like Dart's `SecureSocket` and `SecureServerSocket`, with your own check for the other side's certificate.

### Android and desktop
The trust check, client and server are shared in `jvmCommonMain`. Only creating the key is different: desktop uses Bouncy Castle, and Android will use Android Keystore in step 2.

## Two things worth remembering

### 1. Cancelling a coroutine does not stop a blocked socket
A thread waiting in `read()` does not notice cancellation. Closing the socket wakes it up. `closingOnFailure` does this in one place.

The first version of the server missed one case: a connection already waiting for data. A test failed, and the fix was one line in `TlsServer.handle`.

### 2. In TLS 1.3 the client finishes first
The client can believe it is connected **before** the server has checked the client's certificate. If the server refuses, the client gets an error on its first read. So the server never runs any app code for a stranger, but the client must wait for a reply before showing "Connected". The Hello messages in the protocol will do this.

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| Trust exact keys | Certificate authorities, or asking users to install a certificate | No server or account needed, and much harder to fool |
| Hash the public key | Hash the whole certificate | The identity stays the same if the certificate is renewed |
| `ConnectionResult` sealed type | Throwing exceptions to the UI | The compiler helps handle every case, and "wrong key" can't be mistaken for "no Wi-Fi" |
| Java's own TLS + Bouncy Castle for the certificate | Writing certificate code ourselves | Never invent security code |
| At most 16 connections, 10 seconds for a handshake | No limits | A stranger can't use up all the threads |

**OOP and SOLID used**
- **Single responsibility:** trusting, presenting a key, handshaking, connecting and listening are separate classes.
- **Dependency inversion:** the identity and dispatcher are passed in, so tests can supply their own.
- **Encapsulation:** `SecureConnection` can't be created outside this module, so every one has passed the key check.
- **Composition:** `TlsClient` and `TlsServer` both use `TlsHandshaker`. There is no shared base class.

## Test results

Run by Claude on 23 December 2026.

- 18 desktop tests in `core/network` pass, and passed 5 more times in a row.
- They cover 6 attacks: wrong server key, unknown client, no certificate, a copied certificate, older TLS, and a silent stranger holding a connection open.
- To check the tests themselves, the code was deliberately broken in 5 ways in a separate copy. The tests failed every time.
- Android and iPhone code still builds, and the other tests pass.

These were the results of step 1 alone. Step 2 also runs the same tests on Android.

## Interview questions

**1. What does TLS give you?**
Privacy (others can't read it), integrity (changes are detected) and authentication (you know who is on the other side).

**2. What is mutual TLS, and when would you use it?**
Both sides show certificates. It suits device-to-device or service-to-service connections, where there is no user logging in.

**3. What is certificate or key pinning, and what is its risk?**
The app accepts only a specific key. The risk is that if the key changes, connections fail until the app learns the new key. Here, that means pairing again.

**4. Why is an empty `checkServerTrusted()` dangerous?**
It accepts everyone. The connection is still encrypted, but possibly to an attacker.

**5. How do you cancel blocking I/O in coroutines?**
Cancellation is cooperative, so a blocked thread doesn't see it. Run it on an I/O dispatcher, and close the socket when the coroutine is cancelled.

## Your exercise

Write one new test in `TlsConnectionTest`: **two paired phones can be connected at the same time.**

1. Create a second phone identity.
2. In the helper `newServer`, `isTrusted` accepts only one phone. Change it to accept both.
3. Connect both, and check that each gets its own reply while the other is still open.

Then set `MAX_CONNECTIONS` to 1 and run it again. What happens, and why? Set it back afterwards.

## Check it yourself

```bash
./gradlew :core:network:jvmTest
```

In Android Studio, open `TlsConnectionTest` and press the green arrow beside a test to run it alone.

# Step 2: The emulator connects to the Mac

**What it does:** you type the Mac's address on the phone, compare a key on each screen, and the two apps open a secure connection.

## Try it

1. Start the Mac app: `./gradlew :app:desktopApp:run`
2. Run `androidApp` on the emulator. Type `10.0.2.2` and press **Connect**.
3. Allow local network access.
4. Compare the key on the phone with "This device's key" on the Mac. Press **It matches**.
5. The Mac now shows the phone's key. Compare it, then press **Allow**.
6. Press **Try again** on the phone. It shows "Secure connection works".

Then try to break it: press **It is different**, press **Refuse**, or restart the Mac app and connect again. The Mac gets a new key each time it starts, so the phone asks you to check it again. Phase 4 will save it.

## Read the code in this order

1. `core/domain/.../PeerConnector.kt` and `PeerListener.kt`: what the app needs, with no sockets
2. `core/domain/.../PeerAddress.kt`: checks the typed address
3. `core/network/src/androidMain/.../AndroidKeystoreIdentity.kt`: the phone's key
4. `core/network/src/jvmCommonMain/.../TlsPeerConnector.kt` and `TlsPeerListener.kt`: connect the interfaces to the TLS code
5. `.../ProtocolGreeting.kt`: the first bytes both sides send
6. `app/shared/.../connect/ConnectViewModel.kt`, then `ConnectScreen.kt`
7. `app/shared/.../receive/ReceiveViewModel.kt`, then `ReceiveScreen.kt`
8. `app/shared/.../LocalNetworkPermission.kt` and its Android version
9. `app/shared/src/androidMain/.../AppMode.android.kt` and `src/jvmMain/.../AppMode.jvm.kt`: choose the real classes for each platform

## New terms

| Term | Meaning |
|---|---|
| **Android Keystore** | Android's protected store for keys. It signs with the private key, but never gives it to the app. |
| **Runtime permission** | One the user must allow while the app is running |
| **ViewModel** | Holds a screen's state and logic. It survives rotating the phone. |
| **`StateFlow`** | A value that can be observed. The screen redraws when it changes, like Flutter's `ValueNotifier`. |
| **State hoisting** | A composable receives its state and reports events, instead of owning them |
| **Unidirectional data flow** | State goes down to the screen, events go up to the view model |
| **Race condition** | A bug that depends on which of two things happens first |

## How trust starts without trusting a stranger

No connection ever accepts an unknown key, not even the first one.

```mermaid
sequenceDiagram
    participant P as Phone
    participant M as Mac
    P->>M: Connect, trusting nobody
    M->>P: My key
    Note over P: Refuse it, and show it to the user
    Note over P: User: "It matches"
    P->>M: Connect, trusting only that key
    Note over M: Unknown phone. Refuse it, and show its key
    Note over M: User: "Allow"
    P->>M: Connect again
    M->>P: Accepted
```

An attacker in the middle would have to show their own key, and it would not match the other screen.

The Mac also keeps the first unknown key on screen until you answer. Otherwise, a stranger could replace it just before you press **Allow**.

## Three bugs found by running it

These are good interview stories, because the first tests all passed.

**1. The phone crashed when it succeeded.** Closing a TLS connection sends a goodbye message, and the code did that on the main thread. Android forbids network use there. Desktop Java allows it, so desktop tests could not notice. *Fix:* the whole connection runs on the I/O dispatcher. *Test:* `TlsPeerConnectorMainThreadTest` runs on a real Android system.

**2. "No answer" was sometimes shown instead of "not accepted".** This failed about 4 times in 10. The result depended on whether the Mac hung up before or after the phone finished its last message. *Fix:* if the phone has already seen the right key, a lost connection means it was refused. *Test:* 50 refusals in a row must all give the same answer.

**3. The screen showed `device\'s`.** Android string files need a backslash before an apostrophe, but Compose Multiplatform resources do not. *Lesson:* look at the real screen.

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| Refuse, show the key, then trust it | A special first connection that accepts anyone | There is no insecure mode that could be misused |
| Show the full key | Show only a few characters | A short part is easier to fake. Phase 4 replaces this with a QR code. |
| Accept only IPv4 addresses | Accept names too | Typing never causes an internet lookup |
| `AppMode` chooses the classes for each platform | A dependency injection library now | Two classes do not need one. Koin comes in Phase 2. |

**OOP and SOLID used**
- **Dependency inversion:** `ConnectViewModel` knows only `PeerConnector`, so its tests need no network.
- **Interface segregation:** connecting and listening are separate interfaces. The phone never sees listening code.
- **Open/closed:** iPhone can add its own `PeerConnector` without changing the screens.
- **Polymorphism:** Android Keystore and Bouncy Castle identities both work with the same TLS code.

## Test results

Run by Claude on 23 December 2026.

| Where | Tests |
|---|---|
| `core/domain`, Mac | 4 passed |
| `core/network`, Mac | 21 passed |
| `core/network`, Android 17 emulator | 18 passed, including the attacks |
| `app/shared`, Mac, Android and iPhone | 11 passed on each |

In the real apps: connecting, denying the permission, and a closed Mac app all showed the right message. The iPhone app says sending is not available yet.

Checked only by automated tests: **Refuse**, **It is different**, and a changed Mac key.

**Not tested in this step:** real phones, real Wi-Fi and Windows. Android 10 was tested in step 3.

## Interview questions

**1. Why does Android forbid network use on the main thread?**
The main thread draws the screen. A slow network would freeze the app, so Android throws `NetworkOnMainThreadException`.

**2. What is the difference between `StateFlow` and `SharedFlow`?**
`StateFlow` always has a current value and gives it to new collectors, so it suits screen state. `SharedFlow` has no required value and suits events.

**3. Why use `collectAsStateWithLifecycle`?**
It stops collecting while the screen is in the background, which saves work and battery.

**4. How do you test a view model that uses coroutines?**
Replace `Dispatchers.Main` with a test dispatcher, pass in fakes, call its functions, and check the state.

**5. How do you find and fix a race condition?**
Repeat the test many times until it fails reliably, find what depends on timing, and make every order give a correct result. Adding a delay only hides it.

## Your exercise

When the phone is not accepted, the user must press **Try again**. Make the phone retry by itself every 2 seconds, up to 10 times.

1. Write the test in `ConnectViewModelTest` first. The fake can answer `NotAcceptedByPeer` twice, then `Connected`.
2. Change `ConnectViewModel.onConnect`.
3. Make sure that changing the address stops the retries.

Hint: `delay` is skipped in tests that use `runTest`.

# Step 3: Send one file

**What it does:** you choose any file on the phone, press **Accept** on the Mac, and the file appears in `Downloads/Free Setu`. SHA-256 proves that it arrived unchanged.

## Try it

1. Connect the two apps as in step 2.
2. On the phone, press **Choose a file** and pick one.
3. On the Mac, check the name and size, then press **Accept**.

Then try to break it: press **Decline**, press **Cancel** halfway, or send the same file twice.

## Read the code in this order

1. `core/domain/.../Files.kt`: reading and saving a file, as four small interfaces
2. `core/domain/.../SafeFileName.kt`: cleans a name from the network
3. `core/network/.../transfer/TransferMessages.kt`: **start here for the protocol.** (Replaced in [Phase 3](phase-03.md).) Every message and its limits.
4. `.../transfer/TlsFileSender.kt`, then `.../transfer/FileReceiver.kt`: the two halves of a transfer
5. `core/storage/src/jvmMain/.../FolderSink.kt`: saves on the Mac
6. `core/storage/src/androidMain/.../ContentUriSource.kt`: reads on Android
7. `app/shared/.../connect/ConnectViewModel.kt` and `.../receive/ReceiveViewModel.kt`: the new states
8. `core/network/.../transfer/FileTransferTest.kt`: normal use, failures and attacks

## What travels over the connection

```mermaid
sequenceDiagram
    participant P as Phone
    participant M as Mac
    P->>M: Offer: name and size
    Note over M: Clean the name, then ask the user
    M->>P: Accepted
    loop 64 KB at a time
        P->>M: Bytes of the file
    end
    P->>M: SHA-256
    Note over M: Compare, then make the file visible
    M->>P: Saved
```

Both sides calculate the SHA-256 while the bytes pass by, so the file is read only once.

## New terms

| Term | Meaning |
|---|---|
| **Streaming** | Handling a file in small pieces. A 4.5 GB file needs only a 64 KB buffer. |
| **SHA-256** | A short fingerprint of data. If one bit changes, the result is completely different. |
| **Content URI** | Android's address for a file, such as `content://...`. You get access to that one file, never its path. |
| **Partial file** | A hidden temporary file, used until the transfer is complete |
| **Path traversal** | An attack that uses a name like `../../.ssh/key` to write outside the save folder |
| **Backpressure** | A slow receiver makes the sender wait, so data does not pile up in memory. TCP does this for us. |
| **`CompletableDeferred`** | A value that arrives later, like Flutter's `Completer`. The receiver waits on one until you press a button. |
| **Sparse file** | A file with a large size that takes almost no disk space. Used for the 4.5 GB test. |

## Android and desktop

| | Android (sends) | Mac (receives) |
|---|---|---|
| File access | System file chooser gives a content URI | Normal path in `Downloads/Free Setu` |
| Storage permission | None needed | None in our code |
| Transfer code | **Shared** | **Shared** |

## Keeping received files safe

A paired phone could still be hacked, so nothing it sends is trusted.

| Attack or problem | Protection |
|---|---|
| Name like `../../.ssh/authorized_keys` | `SafeFileName` removes `/` and `\`. `FolderSink` checks the final path again. |
| `photo[hidden character]gpj.exe` displayed as `photoexe.jpg` | Characters that change text direction are replaced |
| Replacing one of your files | A second `photo.jpg` becomes `photo (2).jpg` |
| A name that claims to be 60 KB long, or a negative size | Refused before the user sees anything |
| A damaged or incomplete file | Deleted. It never gets its real name. |

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| Accept/Decline now | Wait for Phase 3 | Our own rule says nothing is saved before the receiver agrees |
| New `:core:storage` module | Put files in `:core:network` | Saving a file has nothing to do with sockets |
| A hidden `.part` file, then rename | Write directly to the final name | You can never open half a file by mistake |
| Small hand-written messages | A serialization library now | There are only four messages. Phase 3 designs the full protocol. |
| Android's own chooser | FileKit now | It is one function. FileKit can come when desktop also sends files. |
| Cancel by closing the raw socket | Close the TLS socket | A TLS close can wait for a blocked write. If the Mac freezes, Cancel would freeze too. |

**OOP and SOLID used**
- **Single responsibility:** the receiver runs the protocol, `FolderSink` saves, and `SafeFileName` cleans names.
- **Interface segregation:** `FileSource` reads and `FileSink` saves. The phone never sees saving code.
- **Dependency inversion:** `FileReceiver` gets a `FileSink`, so tests save to memory and can pretend the disk is full.
- **Encapsulation:** `SafeFileName` has a private constructor. An unclean name cannot exist in that type.

## Test results

Run by Claude on 23 December 2026.

| Where | Tests |
|---|---|
| `core/domain`, Mac | 11 passed |
| `core/storage`, Mac | 6 passed |
| `core/network`, Mac | 39 passed |
| `core/network`, Android 17 and Android 10 emulators | 36 passed on each, including the attacks |
| `app/shared`, Mac, Android and iPhone | 19 passed on each |

Claude also broke the code on purpose in 9 ways, in a separate copy. The tests caught all 9.

In the real apps, Android 17 emulator to packaged Mac app:

| Check | Result |
|---|---|
| Photo, 3.7 MB | Arrived, SHA-256 identical |
| File, 4.5 GB | Arrived in about 6 minutes, SHA-256 identical |
| Memory during the 4.5 GB | Phone 72 to 79 MB, Mac 52 to 121 MB. It did not grow with the file. |
| Before Accept | Nothing on the Mac, not even the folder |
| Decline | The phone says so, and nothing is saved |
| Cancel partway | Both sides stop, and the partial file is deleted |
| Same photo twice | Saved as `photo test (2).png` |

The same photo and a 4.4 GB file also arrived unchanged from an **Android 10** emulator. Phone memory stayed at 68 to 70 MB, and Mac memory between 107 and 193 MB. Android 10 shows no network permission question, because that permission only exists on Android 17 and later.

**A lesson about measuring speed:** the Android 17 emulator sent about 12 MB/s, and the Android 10 emulator about 75 MB/s, with the same app. The Android 17 emulator's virtual Wi-Fi was the limit. Never judge an app's speed on an emulator.

**Not tested:** real phones, real Wi-Fi and Windows. Checked only by automated tests: a full disk and a damaged file.

## Known limits

- Keep the phone app open while sending. Android may stop it in the background until a later phase adds a foreground service.
- Only the phone can cancel. If it cancels while the Mac is still asking, the Mac notices only after you press **Accept**.
- The Mac deletes a partial file when the app closes normally. If the app crashes, a hidden `.part` file can remain.

## Interview questions

**1. How do you send a 10 GB file without running out of memory?**
Stream it through a small fixed buffer. Read a piece, send it, and reuse the buffer.

**2. TLS already detects changes. Why also use SHA-256?**
TLS protects the data on the network. SHA-256 covers the whole path between the two apps, including mistakes in our own code, and proves that the file is complete.

**3. How do you stop path traversal?**
Never use the received name as a path. Remove separators, then check that the final path is still inside the folder. Two independent checks are safer than one.

**4. Why write to a temporary file first?**
Renaming happens in one step, so users see either the complete file or nothing.

**5. How do you stop blocking I/O when a coroutine is cancelled?**
Cancellation does not interrupt a blocked socket. Close the socket from another thread, which makes the read or write fail at once.

## Your exercise

Show the speed while sending, for example "12.4 MB/s".

1. Write a pure Kotlin class that receives `(time, bytes)` and returns the average speed of the last 3 seconds. Write its test first.
2. Use it in `ConnectViewModel` when a `SendEvent.Sending` arrives.
3. Show it in `TransferProgressBar`. Reuse `fileSizeText`.

Hint: pass in a `TimeSource`, so the test can use `TestTimeSource` and never has to wait.
