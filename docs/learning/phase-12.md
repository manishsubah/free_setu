# Phase 12.1 — UI polish and motion

Shared Compose screens now give visual feedback when a device becomes available, a screen opens, a transfer advances or a file finishes. The transfer protocol and storage formats stay unchanged.

## Read in this order

1. `AppNavigation.kt` and `AppScaffold.kt` handle tab selection and detail transitions. Desktop tabs fade. On phones the selected indicator moves, avoiding the cost of blending two full screens. Opening and closing details follows the reading direction.
2. `Buttons.kt`, `Panel.kt`, `ScreenTitle.kt` and `Typography.kt` define touch targets, borders, size changes and text hierarchy.
3. `DevicesScreen.kt` and `PairingBridge.kt` show availability and draw the first pairing illustration. The file moves once so an idle screen can stop drawing frames.
4. `SendSection.kt` observes the file selection separately from byte updates. Recomposition is Compose running UI code again when its inputs change. Narrowing those inputs keeps unrelated work out of progress updates.
5. `TransferProgressBar.kt` calculates the percentage from byte counts. `LabeledProgressBar.kt` uses a 100 ms tween, a timed interpolation between values, to smooth the bar. Sending the last byte can still leave work pending. The success check in `Messages.kt` follows the result.
6. `HistoryScreen.kt` uses direction icons and stable keys. A key identifies the same entry even when a newer transfer pushes it down the list.

## Verification

The selected JVM and Android host suites reported 541 tests with zero failures, errors or skips. Android debug assembly, desktop classes and shared iOS simulator compilation passed.

On Mac and an Android 17 Pixel 10 emulator, isolated test builds sent two 24 MiB files each way using a throttled relay, preconfigured pairing and automatic acceptance. All four destination SHA-256 hashes matched. Checks covered empty and paired Devices, pairing navigation, progress, completion, History, Settings and Back.

Mac warm navigation samples had a median frame interval of 8 ms and a peak of 44 ms. The software-rendered Android emulator still showed stutter (46 ms median, 62 of 79 frames flagged). On a GPU-accelerated Android emulator with the regular debug app, six warm tab changes measured 17 ms median and 20 ms at the 95th percentile. Three pairing and Back cycles measured 17 ms and 21 ms respectively. These are short debug samples. Physical phone performance and disabled animations remain unverified.

## Interview questions

1. **Why use bytes for the label?** A floating-point fraction can round to one before the last byte arrives.
2. **Why separate completion from 100%?** The receiver may still be finalizing the file.
3. **Why avoid a looping illustration?** Each extra frame costs CPU or GPU time even when the user is idle.
4. **Why key history entries?** Compose can track the right row through insertions and animate its movement.
5. **Why report the 95th percentile?** The median can hide occasional slow frames.

## Exercise

Extend `TransferProgressBarTest.kt` with a 99-of-100-byte case. Then try a slow transfer and observe when the percentage reaches 100 and when the success check appears.

# Phase 12.2 — Desktop file drops

Drag files into the desktop window, review their names and choose a device. Cancel discards the new drop. The existing file picker remains available for keyboard users. Android continues to use the system Share menu.

## Read in this order

1. `main.kt` launches `DesktopApp.kt`. The Compose drop target listens across the window and displays feedback during a drag. A move action can authorize the source to remove files, so the target only completes copies. Hold Option on Mac or Ctrl on Windows if the source proposes a move.
2. `DesktopDrop.kt` snapshots the native list while the source still exposes it. It limits the raw count to 1,000 before removing duplicates. A coroutine checks metadata on an I/O thread. One invalid entry rejects the whole batch so users never unknowingly send a subset.
3. `SafeFileName.kt` identifies control characters and text direction overrides that can disguise extensions. Validation also rejects directories, missing files, symbolic links and paths resolving inside the app data folder. A symbolic link redirects a path to another location.
4. `DesktopApp.kt` lazily draws the visible review rows. Confirming hands the selection to `SendController.share`, the same entry point used by Android's `ShareActivity`. The Devices screen waits for a recipient. A drop never starts a network transfer by itself.
5. `PathSource.kt` checks again at open time. A time-of-check to time-of-use race means a path may change after validation. The desktop reader refuses to follow a final symbolic link and obtains the size and content from one open channel, including when reopening for resume. This does not freeze the file or its parent directories.

## Verification

- `DesktopDropTest.kt` covers malformed lists, duplicates, the count limit, Unicode, disguised extensions, missing files, folders, links and private data. `PathSourceTest.kt` covers swapping a selected file for a link.
- Mac testing used synthetic AWT events on the running Compose window and accessibility actions. A copy showed two names, confirmation opened the device chooser, Cancel cleared the review, a move failed and a folder invalidated the batch.
- The Android 17 Pixel 10 emulator opened the chooser for a content URI, cleared it on Do not send and rejected a raw file URI. The emulator ran with a temporary read-only snapshot.
- The checks exercised selection and cancellation. A manual Finder drag, Windows behavior and live transfers between paired devices were outside this run.

## Interview questions

1. **Why copy only?** The drag source may delete originals after a successful move.
2. **Why snapshot the list early?** The operating system can release the payload when the drop callback returns.
3. **Why limit the count before deduplication?** An oversized list of duplicates still costs time and memory.
4. **Why check paths away from the UI thread?** Even metadata reads can stall on removable drives.
5. **Why check links again at open time?** A file can change while the user reviews the selection.

## Exercise

Add a test that drops two files with identical names from different directories. Verify that both survive in the original order.

# Phase 12.3 — Adaptive phone and laptop layouts

Devices and Settings stack their sections in narrow windows and place them side by side when both fit. History moves the date and file size beside the filename in wide windows. These choices follow usable space, so a laptop in a small window can use the same layout as a phone.

## Read in this order

1. `AppScaffold.kt` switches from bottom tabs to a scrollable side rail at 600 dp, or at 480 dp if the window is shorter than 400 dp. A dp is a density-independent unit that helps keep controls at similar physical sizes across displays.
2. `AdaptiveScreen.kt` uses constraints, the size limits supplied by a parent. After navigation and safe insets, two 320 dp panes plus three 24 dp spaces need 712 dp at standard text size. The threshold increases with font scale. A single layout measures each pane once and places it relative to the reading direction. This keeps one set of controls and avoids duplicating state or launching effects twice during resizes.
3. `ScreenColumn.kt` uses the same smaller margins for narrow or short windows. Detail screens keep a readable maximum width.
4. `DevicesScreen.kt` groups pairing and transfer controls beside the list. At 150% font scale and above, decorative icons give way to text. `SettingsScreen.kt` groups name and folder controls beside the key. Folder controls remain desktop-only regardless of window width.
5. `HistoryScreen.kt` keeps one lazy list with stable entry IDs. At standard text size it moves metadata to the trailing edge from 680 dp of usable width. Navigation, confirmation, pairing and file access rules are unchanged.

## Verification

- 416 JVM and 132 Android host tests passed with no skips. Android debug assembly, Mac desktop compilation and shared iOS simulator compilation succeeded. `AdaptiveScreenTest.kt` covers width boundaries, font scaling and compact padding.
- On Mac, an accessibility driver resized the running app from 350 to 1180 pixels in logical window coordinates, including a short 510 × 300 window. The name editor remained open, Cancel worked, the Sent filter survived resizing with sample history records, and pairing and Back worked.
- On an Android 17 Pixel 10 emulator, rotating Settings preserved an unsaved name edit. Devices switched between stacked and side-by-side controls. History stayed selected across rotation. At 320 dp and 200% font size, pairing remained visible and scrolling revealed the receiving status. Display settings were restored.
- These were layout checks. No live cross-device transfer, physical phone test or iOS app interaction was performed.

## Interview questions

1. **Why use available width?** Navigation, system insets and split-screen mode all reduce the space a screen can use.
2. **Why keep the same layout children?** Their state and input controls can survive a change in placement.
3. **Why account for font scale?** Two columns may fit geometrically but leave long labels wrapping on every word.
4. **Why use relative placement?** Compose mirrors the pane positions for right-to-left layouts.
5. **Why keep platform capabilities separate?** Rotating a phone should never expose laptop-only actions.

## Exercise

Add tests for 903 dp and 904 dp at 130% font scale. Explain which width first accommodates two panes.

# Phase 12.4 — Empty states and error recovery

An empty list means a query succeeded with no matching rows. A failure means the app cannot tell what is available. Free Setu now explains these cases separately and gives the user a relevant action.

## Read in this order

1. `Messages.kt` provides a shared heading and explanation for empty states. Errors use a distinct icon, contrasting background and polite live region. A live region lets assistive technology announce a change without taking focus. Messages use local resources and omit raw exception details.
2. `DevicesScreen.kt` explains first pairing. `DevicesViewModel.kt` keeps saved devices when nearby discovery fails. A retry restarts discovery without removing devices or pairing automatically.
3. `DeviceList.kt` replaces the spinner after four seconds with guidance while the search continues. Leaving the empty state cancels the timer. `ChooseDeviceViewModel.kt` uses `flatMapLatest`, which cancels the previous search when a new one starts. A manual address stays available after a failure.
4. `HistoryScreen.kt` distinguishes no transfers, empty filters and an empty older page. `HistoryViewModel.kt` hides stale rows and disables older paging when a read fails. Retry keeps the same filter and cursor. The query starts inside a flow so errors raised before the first result also reach the recovery code.
5. `SettingsViewModel.kt` retries reading the device fingerprint only after a failure. Repeated taps while loading cannot start duplicate reads.

Android and desktop share the same screens and recovery logic. Each still uses its own discovery and identity providers. No storage schema, permission or transport changes are needed.

## Verification

The original History observation test reproduced stale entries after failure. The final run passed 421 JVM tests and 137 Android host tests with no skips. Tests include initial and midstream query errors, single-search recovery, preservation of manual input and duplicate key retry prevention. Android debug assembly, desktop compilation and shared iOS simulator compilation passed.

Mac and the Android emulator exercised empty History filters, navigation to Devices, empty pairing search and invalid address feedback. A temporary one-shot failure on the Sent query verified retry on both platforms. The Mac recovered its sample sent record and both sample records remained visible under All. Android recovered its empty Sent screen. The test failure was removed and normal builds were checked again. Discovery and key read failures were simulated in automated tests. This phase did not repeat live file transfers.

## Interview questions

1. **Why distinguish empty and failed?** An unavailable database cannot establish that a list is empty.
2. **Why keep discovery active after the spinner stops?** The other device may enter pairing mode later.
3. **Why keep the filter on retry?** The same query should recover without changing what the user asked to see.
4. **Why hide exception text?** Exceptions can contain paths or device details that users do not need to troubleshoot.
5. **Why propagate cancellation?** Leaving a screen should stop its work without displaying a false error.

## Exercise

Add a test that loads the second History page, simulates a failed observation, then retries. Check that the first restored ID matches the original second page and only one observer remains active.

# Phase 12.5 — Keyboard and screen reader access

Use Command on Mac or Ctrl on a hardware keyboard with 1 for Devices, 2 for History and 3 for Settings. Tab and Shift+Tab move between controls. Enter and Space activate the focused control. Escape returns from detail screens on Mac. Review prompts still require an explicit decision.

## Read in this order

1. `KeyboardNavigation.kt` maps just three shortcuts. Plain digits, Shift, Alt, combined Ctrl and Command, and activation keys pass through. `AppScaffold.kt` handles the shortcuts inside the app so they share the normal tab actions.
2. `AppNavigation.kt` gives the active desktop tab initial keyboard focus. Focus is the control that receives keyboard input. `KeyboardFocus.kt` listens to existing focus targets and draws a two-tone outline without inserting extra Tab stops. Reading focus in the draw phase avoids relaying out the surrounding screen.
3. `ScreenTitle.kt`, `DeviceNamePanel.kt` and `ChooseDeviceScreen.kt` direct keyboard users to Back or a newly opened field. After the name editor closes, keyboard focus returns to Edit name. Touch users can still choose when to open the keyboard.
4. `HistoryScreen.kt` gives a changed query a new list scroll state while keeping the focused filter composed. `DevicesScreen.kt` exposes a labeled send action and a separate Remove button. `Panel.kt` marks section titles as headings. Semantics are the names, roles, values and actions that assistive technology reads.
5. `LabeledProgressBar.kt` exposes the measured percentage and byte label together. The visual animation runs independently. `Messages.kt` lets the status text announce loading without a second spinner announcement. `CodeQuestion.kt` exposes comparison digits individually, preserving leading zeros. The QR payload stays out of the accessibility description.

## Verification

The JVM suites passed 423 tests and Android host suites passed 139, with no skips. The builds covered Android debug, desktop and shared iOS simulator compilation. The shortcut tests cover both modifier choices, plain typing, unsupported chords and activation keys.

On Mac, a test driver sent key events directly to the running Compose keyboard listener and inspected Java accessibility roles, focus and selection. Tests covered immediate Command-2 on startup, all tabs, filter activation, reverse traversal, name editing, cancellation, pairing and Escape. Dismissing Clear history preserved both sample entries. The first runs exposed lost focus at startup and after canceling an edit. The final sequence passed after fixing both.

On a temporary Android 17 Pixel 10 emulator, Google TalkBack was active during keyboard navigation. Its visible focus moved to a device, its separate removal control, the confirmation dialog and History filters. Back preserved the device. The Sent and Received filters remained usable with doubled text. The testing checked visible focus, accessible controls and actions. Mac VoiceOver, spoken output, touch-only TalkBack gestures and a live transfer were not verified end to end.

## Interview questions

1. **Why keep focus separate from selection?** A user can inspect a different filter before activating it.
2. **Why use two colors for focus?** At least one edge remains visible across light, dark and filled controls.
3. **Why avoid global Enter shortcuts?** Enter must act on the focused control and must never implicitly accept an unrelated prompt.
4. **Why use the measured percentage?** Animation frames can lag behind the real value and produce unnecessary updates.
5. **Why test with a running screen reader?** Inspecting the accessibility tree alone cannot verify how focus moves or how actions are activated.

## Exercise

Extend the shortcut tests with a loop over the remaining number keys and assert that none changes tabs.
