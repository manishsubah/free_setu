# iOS file sharing

The iOS launcher now opens the same Devices, Pairing, Send, History, and Settings screens as the other apps. Pair on the local network using the six-digit comparison. Later connections require the saved peer key. Use the system Files picker to choose what to send and accept each incoming offer before Free Setu saves anything.

## Read in this order

1. `MainViewController.kt` opens the shared app. `Dependencies.ios.kt` connects its screens to the iOS networking, Keychain, storage, and picker implementations.
2. `TlsTransport.ios.kt` uses Network.framework to send and receive over mutual TLS 1.3. Both peers show a certificate and prove they hold its private key. The transport checks the public-key fingerprint before a transfer can start.
3. `DeviceIdentity.ios.kt` keeps the signing key in the Keychain and uses Security.framework to sign its certificate. A certificate can be renewed around the same key without changing the fingerprint.
4. `Bonjour.ios.kt` publishes and discovers the same service types used on the Mac. Discovery supplies an address. Pairing and TLS establish trust.
5. `IosFiles.kt` uses Room for paired devices and history. It streams incoming data into an app-private partial file and publishes it into Files after the shared protocol verifies the checksum. Publishing fails if the target name already exists, then tries a numbered name.

The existing message framing, consent, checksum, and file-name rules are shared by iOS, Android, and desktop. Platform adapters handle sockets and storage. The iOS app is intended for foreground transfers with the matching-code flow. The optional QR scanner remains an Android capability.

## Verification

The iPhone 17 Pro simulator on iOS 27.3 discovered the Mac through Bonjour. Both apps confirmed the same six-digit code and restored the pairing after relaunch. The simulator chose its outbound file with the native Files picker, and both receivers accepted their offers through Free Setu. Each direction saved a 2 MiB file with a matching SHA-256 checksum. A repeat Mac-to-iPhone send on the final build saved a numbered copy. Both copies matched the source and remained in the Files download folder.

The Android debug build and physical iPhone compilation passed. The selected Android host and Mac JVM regression suites passed 361 tests. The transfer check used the simulator and an isolated Mac app profile.

## Interview questions

1. **Why compare the code during pairing?** It binds the two keys seen by TLS to the two devices the users intended to pair.
2. **What makes a saved peer trusted?** The peer proves possession of the private key for the saved public-key fingerprint.
3. **What does Bonjour supply?** The current address and port of a possible peer, which the app verifies during the connection.
4. **Why use the system document picker?** iOS gives the app a copy of just the files the user selected.
5. **When does a received file appear in Files?** After the receiver accepts, all bytes arrive, and the shared code verifies the sender's SHA-256.

## Exercise

Send two files with the same name to the iPhone. Verify that both appear in Files with distinct names and match their source checksums.
