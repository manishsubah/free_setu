# Phase 13.1 — Receive storage and resume safety

The first review covers the destination folder, unfinished files and received filenames.

## Read in this order

1. `SafeFileName.kt` cleans each filename and keeps it within 200 UTF-8 bytes, including any prefix added for a reserved Windows name. A continuation byte belongs to a character that started earlier. The truncation code backs up to the start of that character instead of encoding successive substrings.
2. `FolderSink.kt` checks the desktop download folder before creating, reopening, publishing or removing a partial. Rechecking matters because the destination can change while the receiver waits for acceptance. A symbolic link is a filesystem entry that redirects access to another path. The default folder checks cover the app folder and its Downloads parent. The custom folder check compares its resolved path.
3. `DesktopDownloads.kt` shares the default folder guard between transfer setup and opening the folder. The checks detect redirection present at the time of validation. They do not make a filesystem operation atomic with validation.
4. `MediaStoreSink.kt` uses Android's Downloads provider. A pending row describes a file hidden during a transfer. A checkpoint must contain the canonical positive row ID. A single metadata query checks the row's pending status, owner and exact download folder before the app uses it.
5. `FileSinkContract.kt` verifies results on both platforms. Android 10 may reserve the original filename when the pending row is created. Newer Android and desktop may assign it when publishing. Both files must survive with distinct names and matching contents.

## Verification

The final run passed 568 JVM and Android host tests. The storage suite passed 19 device tests on Android 10 and another 19 on Android 17. The Android 17 network suite passed 148 tests, including consent, resume and TLS interoperability checks. The rebuilt Mac and Android apps launched, and shared iOS simulator compilation passed. Live transfers between the two app windows were outside this run.

## Interview questions

1. **Why validate a destination again after the space check?** It can change before the user accepts the transfer.
2. **Why check the owner and relative folder on Android?** A row ID alone does not identify a pending download that belongs to this sink.
3. **Why compare filenames by byte length?** One character can occupy several bytes in UTF-8.
4. **Why test the two files' contents separately?** A count alone cannot prove each transfer preserved its own data.
5. **Why run instrumentation on older Android?** The provider's publication and naming behavior differs by version.

## Exercise

Extend the filename test with a long extension containing multibyte characters and check that the result stays within the byte budget and is stable when sanitized again.

# Phase 13.2 — Transfer security and recovery across hosts

## Read in this order

1. `TlsPeerListener.kt` uses the saved trust set for incoming connections. `TlsFileSender.kt` checks the saved peer fingerprint when making an outgoing connection and uses bounded backoff to retry interrupted accepted transfers.
2. `FileReceiver.kt` waits for consent before creating a file. A resume must match the saved ID, peer, direction and offered files. The receiver negotiates offsets from its own saved partials and rechecks available space.
3. `TransferState.kt` validates the number and range of offsets and the order of transfer messages. `ResumePlan.kt` checks the partial length and reads the existing prefix for integrity verification.
4. `IncomingTransfer.kt` and `SavingFile.kt` keep incomplete data hidden and publish the file after verification. `Checkpoint.kt` connects transfer progress to the saved Room record.

## Cross-device verification

A temporary test harness ran the production Kotlin sender, receiver, TLS, Room, and storage implementations in a JVM process on Mac and in an instrumented Android 17 Pixel 10 emulator. The harness provisioned test identities and recorded consent through the receiver callback. It used the Mac folder sink and Android MediaStore sink. A loopback relay with ADB forwarding limited traffic to about 350 kB/s per direction and dropped each first connection midway through the file.

| Direction | Published bytes | Offset after interruption | Reconnects | Consent prompts | SHA-256 |
|---|---:|---:|---:|---:|---|
| Mac to Android | 4,194,304 | 1,048,576 | 1 | 1 | Match |
| Android to Mac | 4,194,304 | 1,048,576 | 1 | 1 | Match |

Both endpoints reported success and cleared their pending transfer records. These checks used real sockets and filesystem or MediaStore writes. The harness did not exercise the app UI, discovery, or process restart. The new work in this phase is review and verification. The production fixes from Phase 13.1 were included in the run.

## Interview questions

1. **Why trust the saved fingerprint?** A network address can change or belong to another device.
2. **Why negotiate the offset on the receiver?** The receiver knows how much data is actually present in its partial file.
3. **Why bound reconnect attempts?** The sender should stop trying when recovery does not succeed.
4. **Why verify the complete file after resuming?** Correct size alone cannot confirm that the old prefix and new suffix belong together.
5. **Why check the consent count?** A successful reconnect should reuse the existing acceptance for the same batch.

## Exercise

Use the loopback transfer tests to compare the reported receive progress before and after an interruption. Check that the receiver resumes from a positive offset and that the published size matches the original.

# Phase 13.3 — Low space, full disk and safe recovery

## Read in this order

1. `FileReceiver.kt` checks usable space before creating a file. On resume it checks only the unreceived bytes. A refusal now reports the failure on both devices and leaves the accepted checkpoint available for a later attempt. Completed entries remain successful in the result.
2. `IncomingTransfer.kt` distinguishes a socket interruption from a storage write failure. A recorded interruption can keep the hidden prefix. A partial from a failed write is discarded, since a failing write can leave an uncertain number of bytes on disk.
3. `FolderSink.kt` and `MediaStoreSink.kt` publish only after a successful finish and choose separate names when a completed file already uses the requested name.
4. `FileTransferTest.kt` reproduces a resume refusal with a completed file and an unfinished prefix. It checks both device results, frees capacity in the fixture, and retries the same batch. The receiver appends the suffix, preserves the completed file, and asks for no additional consent.

## Real storage checks

The Mac harness used a dedicated 48 MB mounted disk image. The Android harness temporarily reserved space on the read-only emulator's disposable userdata overlay. The test on each host checked low-space preflight and required the operating system to return `ENOSPC` during an actual write to the production storage sink. It verified cleanup of that failed partial and preserved an existing completed file with the same requested name. After releasing the reserved space, a fresh sink instance reopened a separately retained 1 MiB prefix. The published 2 MiB file had the expected SHA-256 and the existing file stayed unchanged. Neither harness changes a normal app build.

The protocol regression covers the refusal and retry over TLS. The full-disk harness checks the real storage layer on each platform. This phase did not repeat a live cross-device transfer or test app termination under full-disk conditions.

## Interview questions

1. **Why check space before writing?** It gives the user a chance to free space without creating a partial file.
2. **Why can a write still fail after a successful check?** Space is shared with other processes and can change after the check.
3. **What does ENOSPC mean?** The operating system could not allocate space for the write.
4. **Why keep an accepted checkpoint after a low-space refusal?** Once space is available the two peers can continue the same accepted transfer.
5. **Why discard a partial after a write error?** The failed write may have written only some bytes, so it is safer to recover from a known byte sequence.

## Exercise

Add an assertion for the case where the receiver has enough room for the remaining suffix but less room than the total file size.

# Phase 13.4 — Large transfers across app restarts

This phase tested a 160 MiB generated file in each direction on Mac and Android 17. The files transferred concurrently through a loopback relay capped at 2 MiB/s per direction. Both application processes were stopped without an in-app Cancel after the receivers had written at least 20 MiB.

## Read in this order

1. `SendController.kt` accepts a resume action once the user selects the paired device. `ResumeCatalog.kt` reads the pending batch and resolves the saved local source reference. The desktop source is a local path. Android resolves a content URI through its provider.
2. `FileReceiver.kt` looks up the accepted batch by peer and ID. `ResumePlan.kt` derives the offset from the hidden file length and checks that it fits inside the original offer.
3. `OutgoingTransfer.kt` reads and hashes the whole source, including the prefix, but only sends the bytes after the negotiated offset. The receiver hashes its saved prefix and the incoming suffix before publishing.
4. `FolderSink.kt` on Mac and `MediaStoreSink.kt` on Android keep data hidden until the receiver verifies it. The transfer writes its history entry and removes its checkpoint when it completes.

## Verification

| Direction | File size | Receiver resume offset | Result |
|---|---:|---:|---|
| Mac to Android | 160 MiB | 27,459,584 bytes | SHA-256 matched |
| Android to Mac | 160 MiB | 29,949,952 bytes | SHA-256 matched |

Both apps reopened hidden partials from disk with their original device identities. The new processes resumed through the production send and receive controllers. Each leg ran for roughly 70 seconds after resuming. Neither receiver requested consent again. Both apps recorded one send and one receipt, with no remaining transfer checkpoints. Independent source and destination hashes confirmed the results.

The test used the running apps with temporary controls to invoke acceptance and resume. It did not test manual taps or discovery. The normal apps were rebuilt with those controls removed, and 453 JVM and Android host regression tests passed.

## Interview questions

1. **Why stop both processes during the test?** Restarting just the network connection can leave in-memory state available, so it does not prove recovery from disk.
2. **Why record the receiver's exact offset before writing?** UI state can combine several progress events and start at a slightly later byte count.
3. **Why hash the source prefix even though it is skipped on the wire?** The receiver must verify the saved prefix and new suffix against one complete checksum.
4. **Why check the app's history after the checksum?** A correct file alone does not prove that the app recorded its completion or retired the checkpoint.
5. **Why generate the file in chunks?** Test size should be independent of available memory.

## Exercise

Repeat the existing resume regression with a prefix that ends one byte before a chunk boundary. Verify that the first transmitted chunk starts at that exact offset.

# Phase 13.5 — Security coverage and final regression

## Coverage against CLAUDE.md

| Security rule | Verification |
|---|---|
| Use only TLS 1.3, require certificates and check the saved key. The pairing exception can only pair. | `TlsConnectionTest` asserts TLS 1.3 on both ends and checks rejection of older TLS, missing certificates and a different key. `PairingTest.aFileCannotBeSentToThePairingPort` and `PairingCodecTest.pairingAndFilesNeverMix` exercise the pairing boundary. |
| Validate lengths, counts, sizes, offsets and filenames before using network input. | `HostileInputTest` checks frame limits, impossible sizes, too many files and malformed names. `TransferStateTest.malformedAndUnsolicitedResumeInformationIsRefused` checks resume offsets. `FileTransferTest.brokenOffersNeverReachTheUser` checks the receive path. |
| Sanitize names and constrain the final path to the receive folder. | `SafeFileNameTest`, `FolderSinkTest` and the shared `FileSinkContract` cover sanitization, redirected folders and safe publication. `MediaStoreSinkTest` covers Android destination scoping for pending rows. |
| Save only after acceptance or when resuming an accepted transfer. | `FileTransferTest` checks that waiting and declining create no files. It checks that an unknown batch, altered offer, wrong peer or wrong direction cannot resume. The accepted resume tests verify that the prefix and already published files survive. |
| Use established crypto implementations. | Source inspection confirmed JCA and JSSE for hashing and TLS, Android Keystore for Android identities and Bouncy Castle for desktop certificates. `FileHashTest` checks incremental SHA-256 against a known answer. The TLS and identity suites exercise the providers on their respective platforms. Provider choice also requires source review. |
| Keep keys, pairing codes, tokens and full paths out of logs. | `DiagnosticRedactionTest`, `StorageDiagnosticTest` and `DownloadFolderViewModelTest` cover accidental formatting of pairing, checkpoint, database and Settings state. `HostileInputTest.theErrorNeverQuotesReceivedData` covers parser errors. A production source scan checked for explicit logging. These checks do not cover every possible library or future logging path. |

## Changes and reading order

1. `KeyFingerprint.kt` redacts the default diagnostic string while leaving the explicit `hex` field available for pairing, persistence and on-screen display. `PairingInvitation.kt` already redacts its token, and `Matching.kt` redacts the code.
2. `UnfinishedTransfers.kt`, the Room row classes and `FolderChoice` hide local paths, content URIs and checkpoint identifiers from their diagnostic strings. Storage and UI code continue to read the original properties.
3. `TlsConnectionTest.kt` reads the negotiated version from the TLS socket. `FileHashTest.kt` verifies that hashing input in chunks produces the published SHA-256 result.

## Final verification

The final Gradle run passed 435 Mac JVM tests, 140 Android host tests and 170 Android 17 emulator tests, with zero failures or skips. Android debug assembly, Mac desktop compilation and shared iOS simulator compilation passed. The normal apps launched on Mac and Android. This step reused the Phase 13.4 live restart and checksum results and did not repeat the cross-device run.

## Interview questions

1. **Why test the negotiated version?** It verifies what the provider actually selected on each end of a successful connection.
2. **Why redact string formatting?** A routine diagnostic can print a whole object and its nested values.
3. **Does redaction change saved data?** It changes the object's diagnostic string. Explicit properties still carry their original values.
4. **What is a known-answer test?** It checks the result against an independently known input and output pair.
5. **What does the coverage matrix establish?** It ties each rule to observed checks and shows which conclusions also depend on source review.

## Exercise

Add a test that formats a collection containing both pending transfers and pairing invitations. Check that the nested diagnostic strings hide the fixture identifiers.
