# Phase 0: Clean foundation

**The question this phase answers:** can Android and desktop share the same security code? Yes, using a custom source set.

## What was built

- The app is now **Free Setu**, with the ID `com.manishsubah.freesetu`.
- The oldest supported version is Android 10 (`minSdk 29`), which has TLS 1.3 built in.
- The unused `server` module is gone.
- `:core` is split into `:core:domain` and `:core:network`.
- The start screen shows the platform name, and whether TLS 1.3 is available.

## Read the code in this order

1. [settings.gradle.kts](../../settings.gradle.kts): the list of modules
2. [TransportSecurity.kt](../../core/domain/src/commonMain/kotlin/com/manishsubah/freesetu/core/domain/TransportSecurity.kt): the interface, with no platform code
3. [TransportSecurityFactory.kt](../../core/network/src/commonMain/kotlin/com/manishsubah/freesetu/core/network/TransportSecurityFactory.kt): the `expect` function
4. [TransportSecurityFactory.jvmCommon.kt](../../core/network/src/jvmCommonMain/kotlin/com/manishsubah/freesetu/core/network/TransportSecurityFactory.jvmCommon.kt): one `actual` for both Android and desktop
5. [TransportSecurityFactory.ios.kt](../../core/network/src/iosMain/kotlin/com/manishsubah/freesetu/core/network/TransportSecurityFactory.ios.kt): the iPhone placeholder
6. [core/network/build.gradle.kts](../../core/network/build.gradle.kts): where `jvmCommon` is set up
7. [App.kt](../../app/shared/src/commonMain/kotlin/com/manishsubah/freesetu/App.kt): the shared screen
8. [MainActivity.kt](../../app/androidApp/src/main/kotlin/com/manishsubah/freesetu/MainActivity.kt) and [main.kt](../../app/desktopApp/src/main/kotlin/com/manishsubah/freesetu/main.kt): the launchers

## New terms

| Term | Meaning |
|---|---|
| **Target** | A platform Kotlin compiles for: `android`, `jvm`, `iosArm64` |
| **Source set** | A folder of code with its own dependencies, used by one or more targets |
| **`commonMain`** | Code for every target. It can't use Java, Android or Apple APIs. |
| **Intermediate source set** | Code for some targets, not all, such as `jvmCommonMain` |
| **`expect` / `actual`** | `expect` is a promise in common code. `actual` is the real version for a platform. The compiler checks that every target has one. |
| **Gradle module** | A separately compiled part of the project with its own dependencies |
| **`api` / `implementation`** | `api` also shares a dependency with modules that use this one. `implementation` hides it. |
| **Version catalog** | `libs.versions.toml`, the one place for library versions |
| **`@Composable`** | A function that describes UI, like Flutter's `build()` method |
| **`remember`** | Keeps a value between redraws, like a field in Flutter's `State` class |

## How it works

```mermaid
graph TD
    common[commonMain: expect] --> jvmCommon[jvmCommonMain: actual]
    common --> ios[iosMain: actual]
    jvmCommon --> android[Android]
    jvmCommon --> jvm[Windows and macOS]
    ios --> iphone[iPhone]
```

- **Android:** `MainActivity` calls `setContent { App() }`.
- **Desktop:** `main()` opens a `Window` that calls the same `App()`.
- **Both** run the same `JvmTransportSecurity` class, because both have Java's `SSLContext`.
- **iPhone** has no Java, so it needs its own version. For now it honestly reports "not available".

## The problem we hit

Kotlin has a helper named `withAndroidTarget()`, but the first build failed with:

> The 'expect' declaration has no 'actual' declaration

Desktop received the shared code, but Android did not. The helper doesn't match the newer Android plugin for multiplatform libraries. The fix was to select Android by its platform type:

```kotlin
withCompilations { it.target.platformType == KotlinPlatformType.androidJvm }
```

This is a good interview story: a known risk, tested early, found in seconds, and fixed before anything depended on it.

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| `jvmCommonMain` | Copying the code into `androidMain` and `jvmMain` | Security code must not exist twice. A fix could miss one copy. |
| Interface plus a small `expect` function | An `expect class` | Tests can use a fake, and callers depend only on the interface. |
| Two core modules now | All the planned modules now | Empty modules add work and teach nothing. |

**SOLID used:** dependency inversion (the interface is in `domain`, the implementation is in `network`) and single responsibility (each module has one job). `App()` still creates the implementation itself; dependency injection fixes that in Phase 2.

## Interview questions

**1. How is KMP different from Flutter?**
Flutter usually shares everything, including UI, in Dart. KMP lets you choose what to share, from only business logic up to the full UI, and compiles to each platform's own format. Platform APIs can be called directly from Kotlin.

**2. When do you use `expect`/`actual`, and when an interface?**
`expect`/`actual` suits small differences that are fixed when compiling. An interface is better when you need several implementations, dependency injection or test fakes. This phase uses both: an `expect` function that returns an interface.

**3. Why can't `commonMain` use `java.io.File`?**
Common code must compile for every target, and iPhone has no Java.

**4. How do you share code between Android and desktop, but not iPhone?**
With an intermediate source set. Kotlin's default setup has none for Android plus JVM, so you add one to the source set hierarchy.

**5. What is the difference between `api` and `implementation`?**
`api` exposes a dependency to modules that use yours; `implementation` keeps it private. `implementation` gives cleaner boundaries and often faster builds.

## Your exercise

Show the operating system's name on the start screen, for example "Mac OS X" or "Linux".

1. Add `expect fun osName(): String` to `commonMain` in `:core:network`.
2. Add **one** `actual` in `jvmCommonMain`, using `System.getProperty("os.name")`.
3. Add the iPhone `actual`. What happens if you forget it?
4. Show it in `App.kt`.

Before running it, guess what Android will print, and why.

## Test results

Checked by Claude on 23 December 2026, by running the app on each device.

| Device | Start screen shows |
|---|---|
| Android 17 emulator | "Running on Android 17", "TLS 1.3 is available" |
| Packaged Mac app | "Running on Java 21.0.11", "TLS 1.3 is available" |
| iPhone 17 Pro simulator, iOS 26.4 | "Running on iOS 26.4.1", "TLS 1.3 is not available" |

The iPhone result is expected. iPhones support TLS 1.3, but this app has no iPhone connection code yet. All 5 automated tests passed. Windows and real phones have not been tested.

## Check it yourself

```bash
./gradlew :app:desktopApp:run
```

The window should show "Free Setu", your Java version and "TLS 1.3 is available". In Android Studio, run `androidApp` and check for the same TLS line.
