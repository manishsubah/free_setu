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
