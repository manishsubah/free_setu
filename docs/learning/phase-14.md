# Phase 14.1 — Build and test in GitHub Actions

The workflow runs when a pull request changes, after a push to main, or when started manually in GitHub Actions. It uses the repository's Gradle Wrapper and Azul Zulu JDK 21.

## Read in this order

1. `.github/workflows/ci.yml` defines a matrix. A matrix runs the same job setup on several runners, which are the machines that execute the workflow. Android runs on Ubuntu, and the desktop app builds on macOS and Windows.
2. `gradle/libs.versions.toml` contains the Android compile SDK version. The setup step reads the major and minor versions and installs the platform only if the runner needs it.
3. `app/androidApp/build.gradle.kts` defines the Android debug APK. Its job builds the APK, runs the JVM-hosted Android tests, and uploads the APK and test results. The emulator suites can still be run separately with the existing `connectedAndroidDeviceTest` tasks.
4. `app/desktopApp/build.gradle.kts` defines the desktop application. Each desktop job builds a runnable distribution with `createDistributable`. The macOS job also runs the full JVM suite and compiles shared iOS simulator code. Windows runs the portable JVM suites. Platform-sensitive storage and networking checks stay in the full macOS suite.
5. Action revisions are pinned to full commit hashes. The workflow token can read the checkout, and only pushes to main can write the Gradle cache. A cache saves build inputs between runs. Test results are retained for seven days.

The workflow checks debug builds and runnable desktop distributions. Signing and publishing installers are separate release steps.

## Verification

`actionlint` passed. The workflow's Android and macOS Gradle commands passed locally with Zulu JDK 21. The reports recorded 140 Android host tests and 435 JVM tests with zero failures or skips. The debug APK launched on a separate Android 17 emulator, and the packaged Mac app launched with an isolated profile.

The Linux and Windows runners and the full hosted workflow still need their first GitHub run. A push containing the workflow or a pull request triggers it.

## Interview questions

1. **Why use the Gradle Wrapper?** It gives local and hosted builds the same Gradle version.
2. **Why run the desktop build on two operating systems?** A desktop distribution bundles a runtime and executable for the host platform.
3. **What can Android host tests cover?** They run logic on the JVM. Tests of Android Keystore, MediaStore and the real network stack also need a device or emulator.
4. **Why keep pull request caches read-only?** A pull request can reuse existing build inputs without updating the cache trusted by later builds.
5. **Why upload test reports when a build fails?** They help identify the individual failures without rerunning the whole job.

## Exercise

Read a build's test-result artifact and locate the task and test name for a failure. Compare the artifact with the Gradle output in the job log.

# Pre-packaging feature review — Confirm the files you send

The first release plan already has pairing, local discovery, transfers in both directions, Android background transfers and Share, cancellation, resume, History, device names and a desktop download folder. History opens the download location. iPhone file sharing and internet transfers are later roadmap items. The outstanding release checks include Android background behavior on a physical phone and Windows use on a Windows machine.

The Send screen was missing a promised review of the recipient, selected files, and total size. Choosing files could immediately create a transfer offer. Picker selections, Android Share, and desktop drops now converge on a review shown for the paired destination. The user can cancel or explicitly send. The receiver still gets its own Accept or Decline prompt. Resume retains its existing flow.

## Read in this order

1. `SendController.kt` inspects one source at a time on the platform's I/O dispatcher. The dispatcher moves blocking requests off the UI thread. Review opens each source for its name and size and closes it without reading the payload. The batch is refused if any file cannot be inspected or if the total cannot fit in a 64-bit byte count.
2. `SendUiState.kt` distinguishes checking and reviewing from a running transfer. Android's foreground service continues to follow actual transfers.
3. `SendScreen.kt` shows the recipient, size per file, and total. The file list renders only visible rows. The Send action asks for Android local network access when needed.
4. `SendViewModelTest.kt` covers explicit confirmation, cancellation, switching recipients, unavailable sources, bounded inspection, and total size overflow on both JVM test targets.

## Verification

Isolated builds on Mac and an Android 17 emulator staged a 4 MiB file in each direction. Both review screens were ready with no receive prompt. The Mac Send button was activated through the accessibility tree and the Android Send button by a tap. Each app then received an acceptance prompt, and both saved files matched the expected SHA-256. The test staged a picker-equivalent source on Mac and used the shared-selection path on Android. It did not repeat the native picker or external share-sheet gesture. The temporary controls were removed. The final builds passed 441 JVM tests, 146 Android host tests and 170 Android 17 device tests. Shared iOS compilation passed.

## Interview questions

1. **Why separate checking from sending?** Reading local metadata does not require a network connection or a transfer service.
2. **Why close the metadata handle immediately?** The preview can remain open while the user decides. Holding descriptors wastes resources and may lock files.
3. **Why reject an unreadable selection?** A user should know which complete batch will be offered.
4. **Why retain receiver consent?** The sender chooses what to offer. The receiver chooses what to save.
5. **Why check that totals fit in a Long?** Adding huge sizes can otherwise wrap into a misleading number.

## Exercise

Add a test for a batch with one empty file and verify that the review reports zero bytes and still waits for confirmation.

## Locked transfers and Windows checks

- **Android 17 emulator to Mac while locked passed.** Free Setu paired through address entry and matching six-digit codes. The emulator selected a 256 MiB file through Android's file picker, and the Mac accepted the transfer. After the Mac received the first 6,356,992 bytes, the emulator went to sleep in the background with its swipe lock screen enabled. At all 15 samples through completion, Android reported the lock screen active and no display wake. The transfer service ran in the foreground, and the Mac copy matched the emulator source SHA-256.
- **Mac to Android 17 emulator while locked passed.** The Android app accepted a 1 GiB file from the Mac app. Its receive service was active when the emulator went to sleep. Android's lock screen was active while the file was still pending and at all four samples through completion. The completed Android download was 1,073,741,824 bytes and matched the Mac source SHA-256 (`0a9b666a6e3cf074ab82891c1c3d1b63b421dcdc2c1cd589411c3af2605f878c`). The Mac used a copied test profile with a loopback ADB port forward to reach the previously paired emulator.

- **Mac to Android while locked passed.** The normal apps paired over Wi-Fi with the six-digit comparison flow. The Android 16 phone accepted a 256 MiB file. I pressed Home and locked the phone while the transfer was active. Android reported its transfer service in the foreground and the device in Dozing. The file appeared about 49 seconds after locking, with the phone still dozing. Its SHA-256 matched the Mac source.
- **Android to Mac passed the integrity check twice.** A 256 MiB file selected through Android's file picker arrived on the Mac 86 seconds after locking the phone. The phone woke before completion. A second copy finished over Wi-Fi after the USB debugging connection dropped. Both copies matched the source SHA-256 (`0af0acb71300e32d3aece66e3a36164313750aebd185a8f0c0d23f79981cb10f`). Verification with the phone locked through completion is pending because USB debugging repeatedly disconnected.
- **Windows is pending.** The owner plans to verify the Windows app after pushing the changes.

## Android and macOS package verification

- **Android APK.** Gradle assembled the release variant and ran its release lint checks. The installable APK in `build/distributions` uses the local Android test signing key. Signature and 16 KiB ZIP alignment checks passed. The exact APK installed on a clean Android 17 emulator and passed a cold launch, Settings and History navigation, and a cold relaunch. A streamed install also succeeded with the standalone APK.
- **Apple silicon DMG.** Gradle packaged the app with its own Java runtime. The final disk image includes an Applications shortcut. I verified and mounted the image, copied the app to a test Applications folder, ejected the image, and verified the copied app's code signature. The installed app created a clean profile and opened its receiver on initial launch and relaunch. macOS UI automation was unavailable, so this check used the app process, database, and listener. The bundle is ad-hoc signed and Apple distribution validation requires production signing and notarization.
