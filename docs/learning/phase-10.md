# Phase 10.1 — Keeping unfinished files

If a connection drops after 6 GB, the receiver needs a way to find those bytes again after a restart. This step verifies the storage layer. The transfer still needs to save the file ID and agree with the sender on where to continue.

## Read in this order

1. `Files.kt` defines the contract. Closing an unfinished file normally deletes it. Call `keep()` before closing to retain it. A `PartialFileId` identifies it within its storage provider.
2. `FolderSink.kt` uses a hidden file with a random name on desktop. It checks the name and rejects symbolic links before reopening. Append mode writes after the existing bytes. The first file creation per sink triggers cleanup of partial files older than seven days.
3. `MediaStoreSink.kt` uses a pending Android Downloads entry. Pending means the file is still being written. The sink checks that the entry is still pending before reopening it.
4. `FileSinkContract.kt` exercises both implementations. The platform tests cover details such as desktop file expiry.

Keeping a separate ID lets two transfers use the same display name without confusing their unfinished files. Publishing only after completion keeps incomplete downloads out of the user's way.

## Verification

Adding missing imports in `FolderSink.kt` restored compilation. No test changes were needed. Run both suites with an emulator connected.

```sh
./gradlew :core:storage:jvmTest :core:storage:connectedAndroidDeviceTest
```

36 JVM tests and 14 Android 17 emulator tests passed.

## Interview practice

1. Why append? Opening in overwrite mode can erase bytes already received.
2. Why reject symbolic links? A link can redirect a write outside the download folder.
3. Why check pending status? A finished download belongs to the user.
4. Why delete by default on close? Cancellation should clean up unless the caller explicitly retains the file.
5. Does file length prove integrity? No. Different contents can have the same length. Resume still needs whole-file verification.

## Exercise

Add a shared test that keeps and reopens a file twice, writes a different byte each time, and checks the final byte order.

# Phase 10.2 — Remembering unfinished transfers

An interrupted transfer has two kinds of state. The file system holds the bytes. Room holds enough information to find the file and identify the original offer when the app opens again.

## Read in this order

1. `UnfinishedTransfers.kt` defines a batch and its ordered entries. A sender records a local path or content URI. A receiver records the ID of a hidden partial file.
2. `AppDatabase.kt` upgrades version 1 to version 2 with a Room auto-migration. Room compares the checked-in schemas and generates the SQL that adds the table. Existing pairings stay in place.
3. `RoomTransfers.kt` inserts the entire list together. The composite primary key combines the local batch ID and file position, so identical names can appear twice. A foreign key connects the batch to a paired device. Deleting the pairing removes its rows automatically.
4. `Checkpoint.kt`, `OutgoingTransfer.kt` and `FileReceiver.kt` start records only after acceptance. The sender records confirmations. The receiver links the partial file before writing data and records publication before acknowledging success.
5. `IncomingTransfer.kt` and `SavingFile.kt` keep a recorded partial on connection loss while the sender is still paired. A normal completion or explicit cancellation clears the batch. If a checkpoint cannot be created, the transfer can still run.

## After reopening

Call `pending(peer)` to load that peer's batches. Starting a batch or reading pending batches expires metadata seven days after creation. Disk cleanup is independent. A missing partial must be treated as unavailable. For an existing partial, read its actual size. Writing a database counter after each network chunk would add work and could leave the count out of sync with the bytes.

The desktop path and Android URI stay local. A URI alone cannot renew a temporary permission. The sender may need to select the source again. The two devices currently generate separate local IDs. The next protocol step must establish a shared ID and check the authenticated peer, file list and existing bytes before continuing. This step does not automatically reconnect.

## Interview practice

1. Why use a migration? A destructive rebuild would forget trusted devices.
2. Why record the peer key? A display name can change or be shared by several devices.
3. Why store the index? Names and sizes can repeat in a batch.
4. Why record the partial before writing? A process can die without running cleanup.
5. Why use a real database in restart tests? A fake cannot exercise SQLite persistence, migration or cascading deletes.

## Exercise

Write a test that starts two batches for one peer, removes one batch, reopens the database and checks that the other is unchanged.

## Cross-device verification on 26 December 2026

Ran the Mac app and Android 17 emulator together using isolated app data. Temporary test code supplied the paired peer fingerprints and drove the real send and receive controllers. A loopback relay with ADB forwarding carried the TLS traffic and closed each large transfer after about 32 MiB of encrypted traffic. The test did not exercise the picker, pairing screens, discovery or physical Wi-Fi.

Both 1 MiB control transfers matched the source SHA-256 and left zero pending records. Both 64 MiB transfers reported interruption. After that, both processes were killed and cold-started. Each fresh process loaded one incoming and one outgoing record with unchanged metadata. The receiving app read the partial through its storage provider. Each SHA-256 matched the corresponding source prefix before and after restart.

| Direction | Bytes retained | SHA-256 of partial and matching source prefix |
|---|---:|---|
| Mac to Android | 33,423,360 | 4263ac2fcc46dc993d202786ac05073fd38ae23f98364c1b27850b20377d32bd |
| Android to Mac | 33,488,896 | 32e189044f259f94fe852ff5e492018210e29e5f7d6cdf892740f8ca0efedebe |

An independent SQLite check confirmed the source references and partial IDs were present. The temporary controls were removed and both normal builds compiled again. Killing an app during active writes and resuming the transfer were outside this run.

# Phase 10.3 — Agreeing on where to continue

Suppose Android offers 64 MiB. The Mac saves 33,488,896 bytes before the network disconnects. The sender may have written more bytes to its socket. Only the Mac can tell how many reached its file. Its answer tells Android to send the remaining 33,619,968 bytes.

## Read in this order

1. `Message.kt`, `MessageCodec.kt` and `ProtocolGreeting.kt` define protocol version 4. A fresh offer carries a random UUID. Both peers store it after acceptance. Both apps must upgrade. Earlier records have unrelated local IDs and cannot be matched safely.
2. `FileSender.kt` and `TlsFileSender.kt` expose an explicit `ResumableFileSender.resume` call with the original ID, paired peer, addresses and sources. Selecting the same files for a fresh send still requires acceptance.
3. `FileReceiver.kt` checks the authenticated peer, direction, saved ID and ordered names and sizes. A missing or expired batch is declined. A matching batch already has consent.
4. `ResumePlan.kt` reads the actual partial sizes and checks remaining disk space. The peer never supplies a storage path. The answer has one entry per original file.
5. `TransferState.kt` checks the answer on both ends. `OutgoingTransfer.kt` hashes each whole source and streams its suffix. `IncomingTransfer.kt` hashes the stored prefix before appending. The existing whole-file hash check still gates publication.

| Answer entry | What happens |
|---|---|
| null | Already published. Skip this index. |
| 0 | Missing or empty partial. Start at the beginning. |
| Positive byte count | Continue at that position. A count equal to the file size still requires a final hash. |

A 24 KiB answer limit accommodates 1,000 decimal offsets. Other control messages retain their existing limits. The list must have the exact file count, and every numeric entry must be within the file size. A fresh acceptance cannot include offsets.

## Mac and Android 17 emulator verification

Both directions used a 67,108,864-byte file. The apps ran with isolated data, temporary test controls and preconfigured paired fingerprints. A local TCP relay over ADB interrupted TLS traffic near halfway. Both processes were then stopped and restarted. The controls reopened the original desktop path or Android content URI and invoked the production resume API. The relay allowed the second connection to finish.

| Direction | Stored bytes and first reported offset | Payload remaining | Encrypted sender traffic on resume |
|---|---:|---:|---:|
| Mac to Android | 33,423,360 | 33,685,504 | 33,787,033 |
| Android to Mac | 33,488,896 | 33,619,968 | 33,679,972 |

The before and after records matched across each restart. Both partial hashes matched their source prefixes. Both finished files matched the original SHA-256 values. Independent SQLite queries found zero pending rows on both devices. The temporary controls, test package and relay were removed.

This exercise covered the protocol and storage paths. It did not exercise physical Wi-Fi, picker permission renewal, automatic retries or a Resume screen. A changed prefix fails integrity verification. Automatic recovery from changed content is still pending.

## Interview practice

1. Why use a shared ID? Two different transfers can have the same ordered names and sizes.
2. Why authenticate the peer as well? An ID identifies a batch and does not authorize access.
3. Why use a Long? A signed 32-bit byte count overflows at 2 GiB.
4. Why distinguish a full partial from a published file? The receiver may have crashed before verifying or publishing it.
5. Why read the source prefix again? Some Android content streams cannot seek, and the final hash covers every byte.

## Exercise

Write a test with three files. The first is published, the second has a 5 GiB partial, and the third is empty. Verify the next legal file index and the remaining byte count without allocating a large buffer.

# Phase 10.4 — Automatic reconnection and changed files

## Read in this order

1. `TlsFileSender.kt` owns one send operation across multiple connections. It waits 1, 2, 4, 8 and 16 seconds before retrying an interrupted transfer. Connection and transfer time are additional. Each attempt authenticates the original paired key again and uses the addresses supplied to the send operation.
2. `OutgoingTransfer.kt` creates fresh streams per connection. It checks the saved source references and ordered names, keeps the accepted ID and uses the receiver's reported offsets. The sender preserves the original file positions when an earlier file was unreadable.
3. `IncomingTransfer.kt` and `FileReceiver.kt` keep the batch available when a disconnect loses the final acknowledgment. A reconnect can learn that a file was already published. A bad partial is deleted before a failed save is reported.
4. `SpeedMeter.kt` drops old samples when progress moves backward. The sender may have written more data into a socket than reached the other device.
5. `FileTransferTest.kt` covers reconnecting over TLS, cancellation while waiting, a lost final acknowledgment, a corrupt prefix, a changed size and a receiver that is briefly busy.

## Recovery decisions

A fresh send needs acceptance. Only an accepted, recorded transfer can reconnect automatically. Cancellation stops the retry timer. An identity mismatch, rejection or missing record cannot grant new consent. Automatic attempts run while the sending app is alive. Relaunching the app does not start sending private files in the background.

If only the suffix changed, the retained bytes still match and appending the current suffix is sufficient. If the prefix changed, the full SHA-256 fails. Version 4 has a single success flag for file saves. The sender retries a failed nonzero offset once for repair. The receiver can then offer zero for the discarded partial and skip completed files. This costs an extra suffix transfer when the prefix changed, but requires no new wire messages.

A size change is different. The receiver only approved the old size. The sender ends the old entry with FileUnreadable, finishes the rest of the batch and offers only the resized entries again. A busy response during that handoff allows a retry because the receiver has not shown a new prompt yet. A refusal ends the offer.

## Interview practice

1. Why increase the delay? Repeated immediate connections waste battery and compete with network recovery.
2. Why reopen the file? A new stream reflects current content and starts at a known position.
3. Why keep the same ID? The receiver needs the original consent and publication records to prevent duplicates.
4. Why verify the whole hash? Equal lengths do not guarantee equal prefixes.
5. Why can the progress bar go backward? Socket buffering lets the sender get ahead of durable receiver storage.

## Exercise

Write a test where the receiver declines a resized file. Verify the sender makes no further offers and an already published file remains untouched.

## Cross-device results on 26 December 2026

Ran the Mac app and Android 17 emulator with isolated test data. Temporary controls started one ordinary send per case and accepted the test offers. They never invoked the resume API. A TCP relay over ADB cut each 32 MiB transfer near halfway and rejected the first reconnect. Both apps stayed open. On the next connection the sender either continued or recovered the changed file.

| Source during outage | Mac to Android | Android to Mac |
|---|---|---|
| Unchanged | Resumed at 16,711,680 bytes | Resumed at 16,711,680 bytes |
| First 1,024 bytes overwritten | Hash failed, resent from zero | Hash failed, resent from zero |
| 1,024 bytes appended | Fresh acceptance for 33,555,456 bytes | Fresh acceptance for 33,555,456 bytes |

The first run exposed a race. The replacement offer could arrive before the previous receiver released its lock. A forced Busy test reproduced the problem. After the fix, all six cases passed on rerun. The unchanged transfers used 16,894,175 and 16,873,325 encrypted bytes respectively after reconnection. Each final file's SHA-256 matched the current source. Both databases had zero unfinished rows.

The receiver still reports intermediate attempt results such as Interrupted, Damaged or Unreadable before the final success. A dedicated reconnecting screen is pending. These checks did not cover physical Wi-Fi changes, address changes, manual picker permissions or process death during retries.

# Phase 10.5 — Resume controls and connection status

## Read in this order

1. In `ResumeCatalog.kt`, follow a paired key to its outgoing Room records. A file reference is a local path on Mac or a content URI on Android. Opening and closing it checks whether the app still has read access.
2. In `DevicesScreen.kt`, `SendScreen.kt` and `ResumeList.kt`, follow the device hint to **Unfinished sends**. Each card identifies a saved batch. **Resume** continues that batch. **Forget** removes its local record after confirmation and leaves the original files alone.
3. In `SendController.kt`, follow the selected ID and peer through a fresh lookup. Reselection must match the original references in order because the receiver tracks files by index. The existing protocol negotiates the actual offset and verifies the content.
4. In `TlsFileSender.kt` and `SendController.kt`, follow a reconnect attempt. Backoff is the pause before trying again. The app keeps the last progress, clears the speed estimate and lets the user cancel during this pause.
5. In `FileReceiver.kt` and `ReceiveController.kt`, follow an interruption with a retained checkpoint. The receiver waits up to 60 seconds before displaying the interrupted result. New progress cancels the timer. The timeout only changes the display. A later manual resume can still use the checkpoint.
6. In `RunningTransfers.kt` and `TransferNotifications.kt`, check how Android keeps a transfer active during recovery. A resumed connection can restore the paired name without another acceptance dialog.

## Interview practice

1. Why only show outgoing batches? The sender has access to the originals and initiates the connection.
2. Why look up the batch again on tap? It may already have finished or the device may have been removed.
3. Why can a saved URI stop working? A document provider can revoke permission even if the URI string still exists.
4. Why show attempt counts only on the sender? The receiver cannot observe failed connection attempts that never reach it.
5. Why reset the speed estimate? Time spent waiting would distort the next throughput sample.

## Exercise

Interrupt a two-file transfer during the second file. Check the completed count after restart. Reselect the files in reverse order and confirm that no connection starts. Then resume in the original order and check that the first file appears only once.

## Mac and Android 17 emulator verification

Used isolated paired test profiles and 32 MiB files. A TCP relay over ADB cut the encrypted connection near halfway. Temporary test controls accepted the initial offers and activated the rendered Compose buttons. The controls were removed before regression builds.

| Scenario | Mac to Android | Android to Mac |
|---|---|---|
| Automatic recovery | Mac showed attempt 2 of 5, Android waited | Android showed attempt 2 of 5, Mac waited |
| Both processes killed and restarted | Resume continued at 16,711,680 bytes | Resume continued at 16,777,216 bytes |
| Original moved before Resume | Prompted for originals, no transfer until restored | Not exercised on device |

Both Devices screens flagged pending sends after restart. Each peer screen showed its outgoing batch. Android notifications reflected both reconnecting and waiting. All five destination SHA-256 hashes matched, and both databases ended with zero unfinished transfers. The tests used a controlled connection loss and programmatic Compose clicks. They did not exercise a physical Wi-Fi change or the native file picker. Automated tests cover selecting matching and mismatched references and forgetting a batch.
