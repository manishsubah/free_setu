# Phase 11.1 — Transfer history in Room

Each device keeps a local history of confirmed files. A batch can have three successful files and one interrupted file. The first three appear immediately, and the fourth appears once it succeeds. This step provides storage for the upcoming History screen.

## Read in this order

1. `TransferHistory.kt` defines a history entry and two operations. Read a page or clear local history.
2. `AppDatabase.kt` and the exported `3.json` add a table through Room's automatic migration from version 2. A migration upgrades an existing database while keeping its data. Older installations can go through versions 1, 2 and 3 in order. Previous transfers without confirmation records cannot be reconstructed.
3. `IncomingTransfer.kt` passes along the final local filename after a successful save, including any number added to avoid overwriting an existing file. `OutgoingTransfer.kt` waits for a positive acknowledgement. If the acknowledgement was lost, the next resume can confirm that the receiver already saved that file.
4. `RoomTransfers.kt` copies the device name, direction, filename, byte count and completion time from the active transfer and its confirmation. A transaction groups the insert and the completion update so SQLite commits both or neither. The condition on the completion flag makes the operation idempotent. Repeating it has the same effect as running it once.
5. `RoomHistory.kt` uses a Flow, a stream of values Room updates when the table changes. A page defaults to 50 rows and accepts at most 200. An indexed integer ID orders entries even if the system clock changes. Pass the last ID as the cursor for older entries. This avoids scanning past every earlier page.
6. `RoomPairedDevices.kt` shares one database across the repositories. The Android and JVM dependency modules expose the same history interface.

## Platform and privacy choices

Android uses the app's private database with backup disabled. Desktop uses the application data directory with owner-only permissions on POSIX systems. Both run database work on the I/O dispatcher. The history table contains display metadata. It omits file contents, paths, content URIs, addresses and pairing keys. Filenames and device names can still be sensitive. Treat them as display text only.

The device name is a snapshot, so renaming or unpairing a device leaves the historical label intact. Clearing history removes the rows while keeping files, pairing records and resume checkpoints. There is no automatic expiry for history. The seven-day expiry still applies to unfinished transfers.

Saving a file and committing SQLite are separate operations. A process crash between them, a missing checkpoint or an unavailable database can leave a successful file absent from history. File delivery remains the priority. Writing from UI state would also risk duplicates when observers restart.

## Verification

- Tested migration from versions 1 and 2, including a version 2 partial file. Tested concurrent confirmations, identical names, final renamed files, sizes over 4 GiB, cursor ordering, clearing and reopening.
- On Mac and an Android 17 emulator, transferred one 4 MiB file each way over the app's TLS connection using ADB port forwarding. Temporary test controls provisioned isolated paired profiles and accepted only test offers. Both SHA-256 comparisons matched.
- Each history started empty. After killing both processes and launching them again, each app returned the same two entries in newest-first order, with unchanged IDs, sizes, directions and timestamps. Both pending lists were empty. The test controls were removed before production builds. No history screen was involved.

## Interview practice

1. Why track a file position? Two different files in one batch may have identical names.
2. Why use a transaction? An interruption between independent writes could leave a history row that gets inserted again on resume.
3. Why avoid using timestamps as a cursor? Multiple completions can share a timestamp, and the clock can move backwards.
4. How does the sender learn a file was saved? The receiver confirms publication or reports it already complete on resume.
5. Why avoid saving a document URI in history? It can reveal private details and its read permission can expire.

## Exercise

Write a test that reads the first two entries, records another transfer and then requests the next page. Verify that the older entries appear once and in the expected order.

# Phase 11.2 — Browsing sent and received files

Open **History** in the Android bottom bar or the Mac sidebar. Use **All**, **Sent** and **Received** to find completed files. Each row shows the filename, direction, paired device name, local completion time and size.

## Read in this order

1. `Routes.kt` and `AppNavigation.kt` register the tab and create a screen with a navigation-scoped view model. The screen lives in the existing transfer feature. It reuses the shared size formatter and the app's navigation layout.
2. `HistoryScreen.kt` collects the screen state while visible. Compose's LazyColumn creates rows as they come into view. Each row uses its local ID as a stable key, so two files with the same name remain distinct.
3. `HistoryViewModel.kt` observes one Room query. It keeps 50 rows for display and reads one extra to decide whether to show **Older**. **Newer** returns to the preceding cursor. A cursor is the ID just above a page. Changing direction cancels the old query and starts at the newest file.
4. `RoomHistory.kt` filters by direction in SQL before applying the page limit. The version 4 migration in `AppDatabase.kt` adds a composite index, an ordered lookup on direction and ID together. The All query uses the existing primary key.
5. `Dependencies.android.kt` and `Dependencies.jvm.kt` format timestamps in the local time zone. **Open Downloads** uses Android's system Downloads view or the app's configured Free Setu folder on Mac.

## Security and UI choices

History stores display metadata. A matching filename cannot prove that a file is the original. Opening a guessed path could launch a replacement file, so the shortcut takes no filename, path or URI from the row. On desktop the target must be a directory and the final directory cannot be a symbolic link.

**Clear history** appears only in All. The dialog explains that it clears all local pages. Cancel leaves the records alone. Confirming clears the history table without touching files or unfinished transfers. Read, clear and folder-opening failures use generic messages that do not disclose internal paths.

## Verification

Transferred two 4 MiB files using isolated Mac and Android 17 emulator profiles and TLS over ADB, one in each direction. Temporary controls paired the test profiles, accepted test offers and activated the rendered Compose buttons. The initial screen was empty on both. Both destination SHA-256 hashes matched. After force-stopping both processes and relaunching, the All screenshots matched their respective pre-restart screenshots byte for byte. Sent and Received each showed the correct single file on both devices.

Android launched its Downloads activity. The Mac shortcut returned without an app error. On both platforms Cancel preserved the two entries and confirming Clear showed the empty screen. The file hashes were unchanged. Temporary controls were removed. Automated tests cover page boundaries, filter changes, live updates, failed operations and migration with existing data.

## Interview practice

1. Why filter in SQL? Filtering a loaded page could hide matches on older pages.
2. Why read 51 entries? The extra row answers whether another page exists without counting the whole table.
3. Why key rows by ID? Names can repeat and positions change when new files arrive.
4. Why cancel the previous query? A result from an earlier filter could overwrite the current screen.
5. Why open a folder? Display names alone cannot identify a file safely.

## Exercise

Create 51 received entries interleaved with sent entries. Open Received, move to the older page, and insert a new sent entry. Verify that the older received entry stays visible and that Newer returns to the first page.

# Phase 11.3 — Editable device names

In **Settings**, choose **Edit name**, enter the name to use with Free Setu and press **Save**. Cancel discards the draft. **Use system name** previews the operating system's name before removing the custom name. A name change affects future pairing sessions. Pair again to refresh a label already stored on another device. Historical names remain snapshots.

## Read in this order

1. `DeviceNamePanel.kt` displays the current name and the editor independently of the fingerprint panel. `DeviceNameViewModel.kt` keeps the draft in memory, blocks duplicate saves and retains the draft if storage fails.
2. `DeviceName.kt` distinguishes editing a local name from cleaning an incoming name. Local input must fit the existing 40 UTF-16 unit limit. An emoji may occupy two units. The editor rejects blank names, malformed text, control characters and misleading direction changes. It normalizes repeated spaces.
3. `DeviceNames.kt` resolves the name for pairing. An override is a saved value that takes precedence over the system default. If reading the override fails, a generic Phone or Laptop label protects a potentially private system name.
4. `RoomDeviceName.kt` and `AppDatabase.kt` add a single local row in schema version 5. An upsert inserts the row on the first save and updates it on later saves. Reset deletes that row. The existing private Room database handles this preference without another library or database connection.
5. The Android and desktop dependency modules supply the system name on the I/O dispatcher. Android checks the system name and model. Mac uses the computer name. The system lookup is skipped during pairing when a custom name exists.
6. The TLS pairing guest and host classes use the resolved name. A matching host takes one snapshot for the UI, announcement and handshake. Pairing still checks the peer's key. A label alone never grants access.

## Verification

Used isolated builds on Mac and the Android 17 emulator. Temporary controls exercised the rendered Settings text field and buttons. They pinned each test device's fingerprint for matching over ADB and accepted only the test peers and files. No saved peer rows were seeded. The test did not exercise manual comparison of the six digits or QR scanning.

- Both started with system defaults. Empty edits did not change storage. Saved Studio Mac and Studio Phone and paired with Mac hosting. Both saved the correct remote name. Cancelling draft edits preserved both saved names.
- Saved Studio Mac 2 and Studio Phone 2. Killed both processes. After relaunch each Settings screen showed its changed name. With Android hosting, re-pairing updated the two Devices screens. Each still had exactly one peer with the same fingerprint.
- Sent one 4 MiB test file in each direction. Both SHA-256 comparisons matched.
- Cancelled the reset preview on both devices and checked that the aliases remained. Confirmed the reset and restarted both apps again. Both followed the system default and retained the trusted peer.
- Removed the temporary controls before the production builds. Storage and view-model tests cover migration, reset, invalid input, concurrent save attempts and read/write failures.

## Interview practice

1. Why keep the name separate from the fingerprint? Names are editable and can be duplicated. The key identifies the peer.
2. Why store only the override? Removing it restores automatic tracking of the system name.
3. Why wait for Save? Drafts may be invalid, and writing on every keystroke wastes work.
4. Why preview a reset? A computer or phone name may reveal personal details.
5. Why resolve the name once per matching session? The advertised name and the name exchanged during pairing should agree.

## Exercise

Add a test that changes the fake system name while a custom override is saved. Verify that pairing still uses the override and that resetting picks up the latest system name.

# Phase 11.4 — Desktop download folder

On desktop, open **Settings → Download folder → Choose folder**. The selected folder receives new batches directly. **Open folder** and the shortcut in History use the current destination. **Restore default** switches future transfers back to Downloads/Free Setu. Existing files stay where they were saved. Android continues to use MediaStore in Downloads/Free Setu.

## Read in this order

1. `DownloadFolderPanel.kt` and `DownloadFolderViewModel.kt` show the desktop controls, prevent overlapping operations and keep the previous choice on cancellation. The panel appears only for a laptop.
2. `DesktopFolderActions.kt` opens a directory-only chooser on the desktop event thread. `DesktopDownloads.kt` validates paths on the I/O dispatcher. A canonical path resolves filesystem aliases to the real location. The app checks access with a temporary file before saving the choice.
3. `RoomDownloadFolder.kt` stores the override in the private Room database. Migration 5 to 6 adds a single preference row when needed and a nullable destination column for unfinished transfers. A null destination on an older batch means the original default folder.
4. `FileReceiver.kt` resolves the local destination once after acceptance. `Checkpoint.kt` and `RoomTransfers.kt` save it on the first row of an incoming batch. The path stays on the receiving device and never enters history or network messages. Resume uses that original destination, even after a settings change.
5. `FolderSink.kt` uses a hidden temporary file and publishes the finished file under an available name. Custom folders have a dedicated partial filename prefix. Cleanup iterates matching files without building a list of every entry. The active sink is reused across transfers.

## Safety choices

A custom folder must already exist. The app rejects filesystem roots, the private application data directory and its descendants, and direct symbolic links. It rechecks the canonical destination when receiving. A missing or inaccessible custom folder causes a save failure. Reconnect the drive or restore access to retry. Automatic fallback could put private files somewhere unintended. Use a directory you control. Filesystem checks cannot prevent every race with other local processes that can modify the directory.

## Verification

Used isolated Mac and Android 17 emulator profiles and actual TLS transfers over ADB. Temporary test controls activated rendered Compose actions and drove the real Swing directory chooser. They were removed before production regression builds.

- Cancel left the default unchanged. Selected Custom Inbox on Mac. The Android Settings screen had no folder panel. A 4 MiB file arrived directly in Custom Inbox.
- Killed both apps and relaunched. Settings still showed Custom Inbox. A second Android file went there. The reverse transfer reached Android Downloads/Free Setu.
- Temporarily moved Custom Inbox. Mac reported CannotSave and Android received the refusal. Nothing appeared in the default folder. Restoring the directory and pressing Try again recovered the setting.
- Interrupted a fourth file after 2,031,616 bytes had reached the Mac partial. Restored the default before reconnection. The resumed file finished in Custom Inbox. The relay carried 2,167,494 encrypted bytes after reconnection.
- Restarted both apps again. The next transfer used Downloads/Free Setu on Mac. All five completed files matched their respective SHA-256 hashes.
- Automated tests cover migration, preserving a partial across restart and reset, duplicate names, unrelated partial files, symbolic links, unavailable paths, invalid selections and duplicate clicks.

## Interview practice

1. Why resolve a destination per batch? A setting change between files must not split a batch.
2. Why keep a local destination on the checkpoint? A partial filename alone cannot locate a file after a folder change.
3. Why create a temporary probe? Permission checks alone can miss actual filesystem restrictions.
4. Why use a separate partial prefix? A custom directory may contain another application's unfinished files.
5. Why avoid saving paths in history? A display record does not grant permission to open a filesystem location.

## Exercise

Add a test that accepts a two-file batch, switches the default between the two writes and checks that both files finish in the original folder. Start another batch and verify it uses the new destination.
