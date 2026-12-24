# Phase 2: App structure and design system

| Step | Status |
|---|---|
| 1. The look: theme and shared components | Done |
| 2. The structure: Koin and feature modules | Done |
| 3. The screens: navigation, Devices and Settings | Done |

# Step 1: The look

**What it does:** the app has its own teal look in light and dark mode. Colors, spacing and shared components live in one module, `:core:designsystem`. The screens work exactly as before.

## Try it

1. Run the Mac app and the phone app.
2. Switch the phone between light and dark mode. The app follows at once.
3. In the phone's settings, set the text to its largest size. Everything still fits.
4. In Android Studio, open `ComponentPreviews.kt` to see every component without running the app.

## Read the code in this order

All paths are inside `core/designsystem/src/commonMain/.../designsystem/`.

1. `theme/Theme.kt`: **start here.** It connects colors and text styles to the whole app.
2. `theme/Color.kt`, `theme/Typography.kt` and `theme/Spacing.kt`
3. `component/Buttons.kt`, then `Messages.kt`, `Panel.kt` and `ScreenColumn.kt`
4. `component/KeyText.kt`: keeps the key lined up at any text size
5. `ColorContrastTest.kt` in `commonTest`: proves that text is readable
6. `feature/transfer/.../connect/ConnectScreen.kt`: how a screen uses all of this

## New terms

| Term | Meaning |
|---|---|
| **Design system** | One set of colors, spacing and components that every screen uses |
| **Color role** | A name for a color's job, such as `primary` or `error`. Screens use the job, and the theme picks the color. |
| **Composition** | Running composables to build the UI |
| **Recomposition** | Running them again when their data changes. Flutter calls this a rebuild. |
| **Skipping** | Compose does not run a composable again when its inputs are the same |
| **CompositionLocal** | A value available to everything below it, like Flutter's `InheritedWidget`. `MaterialTheme` uses it. |
| **Modifier** | An ordered list of size, spacing and behavior for a composable. The order matters. |
| **Live region** | Text that a screen reader announces when it changes |

## If you know Flutter

| Flutter | Compose |
|---|---|
| `ThemeData` | `MaterialTheme` |
| `Theme.of(context).colorScheme.primary` | `MaterialTheme.colorScheme.primary` |
| Wrapping in `Padding`, `SizedBox`, `Center` | `Modifier.padding()`, `.size()`, or an arrangement |
| `child` / `children` | A `content: @Composable () -> Unit` parameter, called a slot |
| `Wrap` | `FlowRow` |
| `SafeArea` | `Modifier.safeDrawingPadding()` |
| `const` widgets, to avoid rebuilds | Skipping, which the compiler adds for you |

**The biggest difference:** Flutter wraps a widget in more widgets. Compose changes one composable with a `Modifier`.

## A bug found while testing

While the permission question was open, the phone switched to dark mode. Then **Allow** did nothing.

**Why:** Android destroys and rebuilds the screen when the theme changes or the phone rotates. The code kept "what to do next" in `remember`, which is lost in that rebuild.

**Fix:** pass the callback when the screen is built, not when the button is pressed. After a rebuild it is registered again, and Android delivers the answer to it. See `LocalNetworkPermission.android.kt`, now in `core/designsystem`.

| Where state is kept | Recomposition | Rotation or theme change | App killed by the system |
|---|---|---|---|
| `remember` | Kept | Lost | Lost |
| `rememberSaveable` | Kept | Kept | Kept |
| View model | Kept | Kept | Lost |

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| Our own module | A folder in `:app:shared` | Feature modules come in step 2, and they may not depend on `:app:shared` |
| `KeyText` receives a `String` | It receives a `KeyFingerprint` | The design system knows nothing about the app's rules |
| Material 3 with our colors | Building every component ourselves | Accessibility, touch sizes and states already work |
| Fixed teal colors | Android's dynamic colors from the wallpaper | The same look on Android and desktop, and contrast that a test can check |
| The key shrinks when text is very large | Let it wrap | Two screens must have the same layout, or comparing is hard |

**OOP and SOLID used**
- **Single responsibility:** a component decides how something looks. The screen decides when to show it.
- **Encapsulation:** the color lists are `internal`. Other modules can only use the theme.
- **Open/closed:** `Panel` accepts any content, so new uses need no change to it.

## Test results

Run by Claude on 23 December 2026.

| Check | Result |
|---|---|
| Color contrast, light and dark | Passed on Mac and iPhone. All tested text reaches 4.5 to 1. |
| All `app/shared` tests | 19 passed on each of Mac, Android and iPhone |
| Android 17 emulator | Correct in light, dark and 200% text |
| Mac app | Correct in dark mode |
| iPhone simulator | Opens with the new look |
| Sending a photo | Arrived, SHA-256 identical |

**Not tested:** the Mac app in light mode, a screen reader, and real devices. The network tests were not run again, because that code did not change.

## Interview questions

**1. What is recomposition, and how does Compose limit it?**
Compose runs composables again when state they read has changed. It skips those whose inputs are the same.

**2. What is the difference between `remember` and `rememberSaveable`?**
`remember` survives recomposition only. `rememberSaveable` also survives rotation, and the system stopping the app in the background.

**3. Why does the order of modifiers matter?**
Each modifier wraps the next one. `padding().background()` leaves the padding uncolored, and `background().padding()` colors it.

**4. Why use color roles instead of color codes?**
The theme can change every color in one place. Dark mode then needs no code in the screens.

**5. What is a slot API?**
A composable that takes other composables as a parameter, like `Panel`. The caller decides the content, so it needs fewer options.

## Your exercise

Add a `WarningMessage` component, for example for "Keep this app open while sending".

1. Use the `tertiary` color role and copy the structure of `ErrorMessage`.
2. Add it to `ComponentPreviews.kt` and check both previews.
3. Add `tertiary` to `ColorContrastTest`.
4. Show it in `ConnectScreen` while a file is being sent. Put the text in `strings.xml`.

# Step 2: The structure

**What it does:** nothing new on the screen. Today's two screens moved to their own module, `:feature:transfer`, and Koin now creates the objects they need.

## The idea

```
app/androidApp, desktopApp, iosApp    start Koin, then show App()
              |
         app/shared                   chooses the real classes
          /        \
feature/transfer   core/network, core/storage
          \        /
         core/domain                  interfaces such as PeerConnector
```

`:feature:transfer` cannot import `TlsPeerConnector`, because its build file does not list `:core:network`. The compiler enforces the architecture, not only good intentions.

## Read the code in this order

1. `app/shared/.../di/Dependencies.kt`: **start here.** Starts Koin.
2. `app/shared/src/androidMain/.../di/Dependencies.android.kt` and `src/jvmMain/.../di/Dependencies.jvm.kt`: the real classes for each platform
3. `feature/transfer/.../TransferModules.kt`: how view models are created
4. `feature/transfer/.../connect/ConnectScreen.kt`: `koinViewModel()` and `koinInject()` in the parameters
5. `app/shared/.../App.kt` and `DeviceRole.kt`: choose the screen
6. `FreeSetuApplication.kt`, `main.kt` and `iOSApp.swift`: each platform starts Koin once
7. `DependenciesTest.kt` in `jvmTest` and `androidHostTest`: finds a missing class before a user does

The step 1 and phase 1 notes mention `app/shared/.../connect` and `/receive`. Those files are now in `feature/transfer`.

## New terms

| Term | Meaning |
|---|---|
| **Dependency injection (DI)** | A class receives what it needs through its constructor. It does not create it. |
| **Container** | An object that knows how to create all the others. Koin is one. |
| **Koin module** | A list of recipes for creating objects. Not the same as a Gradle module. |
| **`single`** | One shared object for the whole app |
| **`factory`** | A new object each time |
| **`viewModelOf`** | A view model that lives as long as its screen, and survives rotation |
| **Composition root** | The one place where real classes are chosen. Here it is `app/shared/.../di`. |
| **`api` / `implementation`** | Whether modules that use this one can also see its dependency |

## If you know Flutter

| Flutter | Here |
|---|---|
| `get_it` | Koin |
| `registerLazySingleton` | `single { }` |
| `registerFactory` | `factory { }` |
| `getIt<Api>()` | `get()` in a module, `koinInject()` in a composable |
| `BlocProvider(create: ...)` | `koinViewModel()` |
| Setup in `main()` | `startDependencies()` |
| A local package in a monorepo | A Gradle module |

## Android and desktop

| | Android | Desktop |
|---|---|---|
| Koin starts in | `Application.onCreate` | `main()` |
| Role | Sends | Receives |
| Real classes | `TlsPeerConnector`, `TlsFileSender`, `AndroidFilePicker` | `TlsPeerListener`, `FolderSink` |

**Why not start Koin in the activity?** Android creates the activity again after a rotation. Starting Koin twice throws an error. The `Application` is created once per process.

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| Koin | Hilt | Hilt works only on Android |
| Koin | Passing everything by hand | It worked for two screens, but step 3 adds more |
| Constructor parameters | Calling Koin inside view models | View models do not know Koin, so tests pass in fakes directly |
| One transfer module | Separate send and receive modules | Both directions share the progress bar, key question and texts. Phones will also receive later. |
| `expect`/`actual` for the module list | An interface | It is one small function per platform |

**The price of Koin:** a missing recipe compiles, then crashes when the screen opens. `DependenciesTest` covers this risk.

**SOLID used**
- **Dependency inversion:** the feature depends on interfaces, and `app/shared` supplies the classes.
- **Open/closed:** iPhone support will add recipes, without changes to view models.

## Test results

Run by Claude on 23 December 2026.

| Check | Result |
|---|---|
| `feature/transfer` tests | 18 passed on each of Mac, Android and iPhone |
| `app/shared` tests, with the new Koin check | 2 passed on Mac, 2 on Android, 1 on iPhone |
| `core/designsystem` tests | 2 passed on Mac, 2 on iPhone |
| Domain, storage and network on Mac | 11, 6 and 39 passed |
| Network on the Android 17 emulator | 36 passed |
| Removing a recipe on purpose, in a copy | The Koin check failed on both platforms, as it should |
| Changing the theme during the key question | The question stayed |
| Sending a photo from the emulator to the packaged Mac app | Arrived, SHA-256 identical |
| iPhone simulator | Opens and shows its message |

**Not tested:** real devices, Windows, and the Koin recipes for iPhone in an automated test. The iPhone app was only opened.

## Interview questions

**1. What is dependency injection, and why use it?**
A class receives its dependencies from outside. You can then replace them, for example with a fake in a test.

**2. How does Koin differ from Hilt?**
Koin finds dependencies while the app runs and works on every Kotlin platform. Hilt generates code and finds mistakes at compile time, but only supports Android.

**3. What is the difference between `single` and `factory`?**
`single` returns the same object every time. `factory` creates a new one for each request.

**4. Why split an app into modules?**
Clear boundaries that the compiler enforces, faster builds because unchanged modules are skipped, and teams that can work separately.

**5. What is the difference between `api` and `implementation`?**
With `api`, users of the module also see the dependency. With `implementation` it stays hidden, so changes to it cause less recompiling.

## Your exercise

Break the app on purpose, then repair it.

1. Remove the `single<FilePicker>` line in `Dependencies.android.kt`.
2. Build the Android app. It still compiles. Why?
3. Run `./gradlew :app:shared:testAndroidHostTest` and read the error.
4. Put the line back. Then try to import `TlsPeerConnector` in `ConnectViewModel.kt`, and explain the compiler error.

# Step 3: The screens

**What it does:** the app has two tabs, Devices and Settings. "Connect by address" opens the sending screen. A laptop can receive while any screen is open, and its questions appear on top. The devices in the list are samples until phase 6.

## Read the code in this order

1. `app/shared/.../navigation/Routes.kt`: **start here.** Every screen as a Kotlin type.
2. `app/shared/.../navigation/AppNavigation.kt`: which route shows which screen, and what Back does
3. `app/shared/.../navigation/AppScaffold.kt`: tabs below on a phone, at the side on a laptop
4. `feature/devices/.../DevicesViewModel.kt`, then `DevicesScreen.kt`
5. `feature/settings/.../SettingsViewModel.kt`, then `SettingsScreen.kt`
6. `feature/transfer/.../receive/ReceiveSection.kt` and `ReceiveQuestions.kt`: the old receive screen, now in two parts
7. `app/shared/.../SampleDeviceDiscovery.kt`: the pretend search (removed in Phase 4)
8. `core/domain/.../DeviceDiscovery.kt` (also removed in Phase 4) and `OwnKey.kt`: the new interfaces

## New terms

| Term | Meaning |
|---|---|
| **Route** | The address of a screen. Here it is a Kotlin object, so a typing mistake does not compile. |
| **`NavHost`** | The place on the screen where the current route is shown |
| **`NavController`** | Opens and closes screens |
| **Back stack** | The open screens on top of each other. Back removes the top one. |
| **`popUpTo`** | Closes screens until it reaches the given one |
| **`launchSingleTop`** | Does not open the same screen twice on top of itself |
| **State hoisting** | Moving state up to the caller. The child receives values and reports events. |
| **View model scope** | Who owns a view model, and so when it is destroyed |
| **Window insets** | The space taken by system bars, the camera and the keyboard |

## If you know Flutter

| Flutter | Here |
|---|---|
| `go_router` | Navigation Compose |
| `GoRoute(path: '/settings')` | `composable<SettingsRoute> { }` |
| `context.push('/connect')` | `navController.navigate(ConnectRoute)` |
| `ShellRoute` | `AppScaffold` around the `NavHost` |
| `LayoutBuilder` | `BoxWithConstraints` |
| `NavigationBar`, `NavigationRail` | The same names |
| `showDialog(barrierDismissible: false)` | `Dialog(onDismissRequest = {})`, shown while the state has a question |

**The biggest difference:** in Flutter you call `showDialog`. In Compose the dialog is on screen because the state says so, and it disappears when the state changes.

## Who owns a view model?

Normally each screen owns its view model, which is destroyed when the user leaves the screen. That suits Devices and Settings.

It does not suit a transfer. If `ConnectScreen` owned `ConnectViewModel`, Back would silently cancel the file. So `SenderNavigation` creates it above the `NavHost`, and it lives as long as the app's window. The laptop does the same with `ReceiveViewModel`.

Android can still stop the whole app in the background. Phase 9 adds a foreground service for that.

## Phone and laptop

| | Phone | Laptop |
|---|---|---|
| Tabs | Below | At the side, from 600 dp wide |
| Devices also shows | "Connect by address" | "Ready to receive", address and key |
| Questions | Inside the sending screen | On top of every screen |

A phone held sideways is wider than 600 dp, so it gets the side tabs too. The code checks the width, not the type of device.

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| Routes as Kotlin types | Text such as `"settings"` | Mistakes are found at compile time |
| Navigation only in `app/shared` | Features that open each other's screens | Features must not depend on each other. They report `onBack`, and the app decides. |
| `belowDevices` slot | `:feature:devices` using `:feature:transfer` | The same reason |
| Our own width check | The adaptive navigation library | A few lines are enough |
| Devices always at the bottom of the stack | A saved stack for each tab | Back is easy to predict with two tabs |
| Questions close only with their buttons | Closing on a click outside | A key question must get a real answer |

## Problem found while testing

The Mac window was too small: the last line of the key was cut off. People must compare the whole key, so the window now opens taller. The drawings made by a test had no title bar and did not show this. The real app did.

## Test results

Run by Claude on 23 December 2026.

| Check | Result |
|---|---|
| Devices and Settings view models | 4 new tests, passed on each of Mac, Android and iPhone |
| All UI module tests | 75 passed |
| Domain, storage and network tests | 92 passed, 36 of them on the Android 17 emulator |
| Phone: both tabs, sending screen, Back | Worked in light mode, dark mode with 200% text, and sideways |
| Mac: both tabs | Worked in dark mode |
| Mac: key and file questions while Settings was open | Appeared on top. Accept opened Devices with the progress. |
| Sending 419 MB, with Back, Settings and a rotation in between | Arrived, SHA-256 identical |
| Empty, error and loading states, and the Mac in light mode | Looked right in drawings made by a temporary test |
| iPhone simulator | Opens and shows its message. It has no tabs yet. |

**Not proven:** a smooth rotation. On the emulator the redraw took up to 2.9 seconds with step 2 and 2.7 seconds with step 3. Android's own Settings app also dropped many frames, so the emulator was overloaded. Check it on a real phone.

**Not tested:** real devices, Windows, and a real screen reader.

## Interview questions

**1. What is type-safe navigation?**
Each route is a serializable Kotlin type, not text. The compiler checks its name and its arguments.

**2. What is state hoisting?**
A composable receives its state and reports events, and its caller owns the state. It is then reusable and easy to test.

**3. When is a view model destroyed?**
When its owner is gone for good, for example when its screen leaves the back stack. A rotation does not destroy it.

**4. How do you keep a transfer running when the user leaves the screen?**
Give the view model a longer-lived owner. To survive the app being in the background, use a foreground service.

**5. How do features navigate without knowing each other?**
They expose callbacks and slots. The app module owns the routes and connects them.

## Your exercise

Add an About screen.

1. Add `AboutRoute` to `Routes.kt`.
2. Give `SettingsScreen` an `onOpenAbout: () -> Unit` parameter and a button. Do not pass it the `NavController`. Why?
3. Show the app name and a Back button on the new screen. Use `ScreenColumn` and `ScreenTitle`.
4. Check that Back goes to Settings, and that the Settings tab stays selected. The second part needs a small change in `TabNavigation`.
