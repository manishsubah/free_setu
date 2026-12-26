# Phase 9: Android background transfers

| Step | Status |
|---|---|
| 1. A new owner for running transfers | Built, waiting for review |
| 2. The foreground service | Built, waiting for review |
| 3. The full notification | Built, waiting for review |
| 4. The Share menu | Built, waiting for review |

The complete test on the real phone is still missing. It comes once, for all four steps.

# Step 1: A new owner for running transfers

**What it does:** a transfer no longer belongs to a screen. If Android destroys the screen, the transfer goes on. When the screen opens again, the progress is still there, or the result.

You see almost no difference yet. This step prepares step 2: a service is useless if the transfer ends with the screen anyway.

## Read the code in this order

All in `feature/transfer/src/commonMain/.../`:

1. `receive/ReceiveController.kt`: `onScreenOpened`, `onScreenClosed` and `startListening`. **The most important file of this step.**
2. `receive/ReceiveViewModel.kt`: what is left of the view model
3. `send/SendController.kt`: the same code as before, with a different scope
4. `TransferModules.kt`: `single` and `viewModel`, and `appScope`
5. `receive/ReceiveUiState.kt` and `send/SendUiState.kt`: moved, not changed

Then the tests with a screen that closes, in `ReceiveViewModelTest` and `SendViewModelTest`.

## Who owns a coroutine?

Every coroutine runs in a scope. When the scope ends, the coroutine is cancelled. So the question "how long should this work live?" is really "which scope should own it?"

| Scope | Ends when | Good for |
|---|---|---|
| `rememberCoroutineScope` | The composable leaves the screen | Scrolling, animations |
| `viewModelScope` | The screen is closed for good. Turning the phone does not count. | Loading data for one screen |
| Our `appScope` | The app process ends | Work the user started and expects to finish |

Before, transfers ran in `viewModelScope`. Now they run here:

```kotlin
single { ReceiveController(get(), get(), appScope()) }   // one for the whole app
viewModel { ReceiveViewModel(get()) }                    // one for each screen
```

**Is that not the same as `GlobalScope`?** No. `GlobalScope` can be used from anywhere, nobody owns it, and a test cannot replace it. Here, the scope is passed in, belongs to one class, and a test uses its own.

## When does listening stop?

Sending is simple: it ends when it is done. Receiving is harder. The phone must listen while the app is open, but not forever after that.

```kotlin
state.map { it.isReceiving }.distinctUntilChanged().collectLatest { isReceiving ->
    if (isReceiving) return@collectLatest
    delay(PAUSE_BEFORE_STOPPING)
    listening?.cancel()
}
```

Read it as: "when nothing has been received for 5 seconds, stop". If a transfer starts during the pause, `collectLatest` cancels the `delay`.

**Why the pause?** Two moments look idle, but are not:

- The user has accepted, but the first data has not arrived yet.
- The transfer is over for us, but the last message is still on its way to the sender.

**Without a screen, nobody can answer a question.** So an open question is declined when the screen closes, and new offers are declined at once.

## Why count the screens?

Android can create the new screen **before** it destroys the old one:

```text
new screen: opened   → 2 screens
old screen: closed   → 1 screen, go on listening
```

With a simple `isOpen = false`, the old screen would switch off the new one.

## New terms

| Term | Meaning |
|---|---|
| **Lifetime** | From when an object is created until nobody uses it any more |
| **Process** | The running app. It can live on without any screen, and Android can stop it at any time. |
| **State holder** | A class that keeps state and changes it. A view model is one, but not the only kind. |
| **`SupervisorJob`** | A failed child does not cancel the others |
| **URI permission** | The right to read one file that the user picked. It is lent, not given. |

## Android and desktop

The code is the same. On Android, a screen can go while the app lives on. On the laptop, closing the window ends the whole app, so there is no difference yet.

## If you know Flutter

| Flutter | Here |
|---|---|
| Upload in a `State` object, cancelled in `dispose` | A coroutine in `viewModelScope` |
| Upload in a `Provider` above `MaterialApp`, or a `get_it` singleton | A coroutine in a Koin `single` |
| Android stops the app: both are lost | The same, until step 2 |

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| Controllers in shared code | Put the transfer into the Android service | The laptop needs the same logic, and it can be tested without Android |
| Keep small view models | Give the controllers to the screens | The view model knows when a screen really closes. Turning the phone is not closing. |
| Listen only while a screen is open or files arrive | Always listen | You decided: new files only while the app is open. That saves battery. |
| A pause of 5 seconds | A new event "completely finished" | Simpler, and the listener did not have to change |

## What was tested

- **Tests first:** 5 new tests failed with the old code, then passed. 2 more came from the check below.
- **12 deliberate mistakes** in a copy: 2 were not noticed at first (opening the screen again within the pause, and listening before the old port is free). Both have a test now.
- **Emulator, Android 17, receiving:** the screen was replaced twice during a transfer of 45 MB. The progress and Cancel were there again, and the SHA-256 was the same.
- **Emulator to the Mac app, sending:** the screen was replaced while the Mac was asking. The question stayed open. Before, it would have closed.
- **Not tested:** the real phone, Windows, and leaving the app for a long time. That is step 2.

**Found, and planned for step 2:** in that last test, the Mac then said "The sender could not read it". The permission for a picked file belongs to the screen that opened the picker, and ends with it. The service must take it over.

## Interview questions

**1. What is the difference between `viewModelScope` and an application scope?**
`viewModelScope` ends when the screen is closed for good. An application scope lives as long as the process. I choose it for work that the user expects to finish, such as a transfer.

**2. Does a view model survive everything?**
It survives turning the phone. It does not survive closing the screen, or Android stopping the process.

**3. Why is `GlobalScope` a problem?**
Nobody owns the work, so nobody cancels it, and tests cannot control it. An injected scope has an owner and can be replaced.

**4. Is an application scope enough for work in the background?**
No. It keeps the coroutine, but not the process. Android can stop the app or block its network. For that, the app needs a foreground service.

**5. Why count screens instead of using a Boolean?**
The new screen can open before the old one closes. With a Boolean, the late "closed" would win.

## Exercise

Change `PAUSE_BEFORE_STOPPING` to zero and run `ReceiveViewModelTest`. Which tests fail, and which real situation does each one describe? Change it back afterwards.

# Step 2: The foreground service

**What it does:** after you accept or send files, you can leave the app, swipe it away or lock the phone. The transfer goes on until it is finished.

## Read the code in this order

1. `feature/transfer/.../RunningTransfers.kt`: one question, "is anything running?"
2. `app/shared/src/androidMain/.../background/TransferServiceStarter.kt`: starts the service, and gives it the right to read the files
3. `background/TransferService.kt`: **the most important file of this step**
4. `app/shared/src/androidMain/AndroidManifest.xml`: the service and its permissions
5. `AndroidFilePicker.kt`: tells the starter which files were picked

## What is a foreground service?

A normal app without a screen is worth little to Android. Android blocks its network after a few seconds, and stops it when memory is needed.

A **foreground service** is a promise: "I am doing something that the user knows about." The proof is a notification that must be visible. In return, Android leaves the app alone.

**The service moves no files.** The controllers from step 1 do that. The service is only the sign on the door, so the shared code does not need to know Android at all.

```text
Controllers ──"something is running"──▶ Starter ──▶ Service: notification, keep awake
     ▲                                                 │
     └──────────── "nothing is running" ───────────────┘ stops itself
```

## The life of the service

```kotlin
override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    startForeground(...)                          // must happen within seconds, or Android stops the app
    stayAwake()
    waitingForTheEnd?.cancel()
    waitingForTheEnd = scope.launch {
        transfers.isAnyRunning.first { !it }      // suspends until nothing is running
        stopSelf(startId)
    }
    return START_REDELIVER_INTENT
}
```

**Why `stopSelf(startId)` and not `stopSelf()`?** A new transfer can start in the same moment in which the old one ends. With the id, Android stops the service only if no newer start is on its way.

## Keep the processor awake

A locked phone puts its processor to sleep. A **wake lock** prevents that. It costs battery, so it must always be released. Ours is held only while the service runs, and a transfer in which nothing moves ends by itself after 30 seconds.

There was also a lock for the Wi-Fi in the plan. Android 14 and later ignore the old one for this purpose, so I left it out. The test on the real phone shows whether something is missing.

## A borrowed key: the right to read a file

When you pick a file, Android gives the app a content URI and the right to read it. That right belongs to the **screen** that opened the picker. When the screen is destroyed, the right ends.

So the starter passes the files to the service, together with the right:

```kotlin
clipData = ...                                         // the files
addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)        // "you may read them too"
```

Now the service has its own right, and it ends when the service stops.

**A detail that the test found:** with the return value `START_NOT_STICKY`, everything worked, but afterwards Android still listed 12 readable files, although the service was gone. With `START_REDELIVER_INTENT`, it was 0. An app should not keep a right that it does not need any more.

## New terms

| Term | Meaning |
|---|---|
| **Service** | A part of an Android app without a screen |
| **Foreground service** | A service that shows a notification, and that Android does not stop easily |
| **Service type** | What the service does. Ours is `connectedDevice`: it exchanges data with another device. |
| **Wake lock** | Keeps the processor on while the screen is off |
| **Doze** | Android's deep sleep when the phone lies unused |
| **Sticky, not sticky, redeliver** | What Android does after the app was stopped: start the service again without the request, not at all, or with the request |

## If you know Flutter

Flutter has no service of its own. Packages such as `flutter_foreground_task` start the same Android service, but usually run your Dart code in a **second isolate** that has to exchange messages with the UI. Here, the service and the screens are in one process and use the same controllers, so no messages are needed.

## Android and desktop

Only Android has this service. A laptop does not stop a program because its window is in the background. Closing the window still ends the app and the transfer there.

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| Service type `connectedDevice` | `dataSync` | `dataSync` is limited to 6 hours a day on Android 15 and later |
| The service only watches | The service moves the files | The shared code stays free of Android, and can be tested without it |
| Koin gives the service its data | `bindService` | Everything is in one process. A binding would only add code. |
| Go on without the service if Android refuses it | Stop the transfer | A transfer that may be interrupted is better than none |

## What was tested

On the emulator with Android 17, always compared with the version from step 1:

| Test | Step 1 | Step 2 |
|---|---|---|
| Receive, app swiped away | Process stopped, transfer interrupted | Finished, same SHA-256 |
| Send, phone locked and in Doze | Stopped | 870 of 900 MB sent while locked, same SHA-256 |

Only with the new version:

- Receive while locked for 50 seconds, locked right after "Accept"
- Send 12 files, swipe the app away **before** the Mac accepts: all identical
- Send while receiving, then swipe away: both finished, and the service ended after the last one
- Kill the app during a transfer: the service came back after 15 seconds, found nothing to do, and stopped
- After every transfer: no service, no wake lock, no readable files
- Android 10: receive, close the app with Back, lock the phone
- 3 unit tests for `RunningTransfers`

**Not tested yet:** the real phone (not connected). It matters most here, because phone makers add their own battery rules.

Android 13 and later show the notification only if the user allows it. Step 3 adds the question.

## Interview questions

**1. When do you need a foreground service?**
When the user started something that must go on without the screen, and they should know about it: a transfer, music, navigation. For work that can wait, WorkManager is better.

**2. Why does a coroutine in an application scope not solve this?**
The scope keeps the coroutine, but Android can still block the network or stop the whole process.

**3. What does `onStartCommand` return, and why does it matter?**
It says what happens after Android has stopped the app. With "redeliver", Android also remembers the request until the service stops, and takes back its rights only then.

**4. How long may an app read a file that the user picked?**
As long as the part of the app that received the right exists, usually the screen. It can pass the right on, for example to a service.

**5. How do you avoid draining the battery with a wake lock?**
Hold it only while there is work, give it one clear owner, and make sure that the work itself always ends.

## Exercise

In `TransferService`, change `stopSelf(startId)` to `stopSelf()`. Then describe in your own words what happens if a second transfer starts in the moment in which the first one ends. Change it back afterwards.

# Step 3: The full notification

**What it does:** while files move, the notification shows the direction, the other device, the file, "2 of 5" and a progress bar, with a Cancel button. At the end, it shows the result.

## Read the code in this order

1. `feature/transfer/.../RunningTransfers.kt`: what is running, and how it ended. **Shared code, without a word about notifications.**
2. `background/TransferNotifications.kt`: turns that into Android notifications
3. `background/TransferService.kt`: `onStartCommand` (Cancel), `keepUpdating` and `show`
4. `background/TransferResultNotifier.kt`: the result, when nobody looks at the app
5. `background/NotificationPermission.kt`: when the app asks

## Decide in shared code, draw in Android code

```text
SendUiState ────┐                     running  ──▶ TransferService        ──┐
                ├──▶ RunningTransfers                                       ├──▶ TransferNotifications
ReceiveUiState ─┘                     results  ──▶ TransferResultNotifier ──┘
```

"Did the user cancel it? Then report nothing" is a rule, not a drawing. In shared code, a test for it takes milliseconds and needs no phone.

## Not too many updates

Progress changes about 10 times per second. Android ignores an app that updates notifications that often. So:

```kotlin
transfers.running.conflate().collect {
    show(it)
    delay(PAUSE_BETWEEN_UPDATES)   // 500 ms
}
```

`conflate()` means: while the collector is busy, keep only the **newest** value. So no old progress waits in a queue, and the last value is never lost.

**A bug that the test found:** the app also called `cancel` for old notifications with every progress step. Android's log said "Shedding cancel, rate limit exceeded". Now it calls only when something has changed.

## Two directions, one service

Android ties a foreground service to **one** notification. When this phone sends and receives at the same time, the second one is an ordinary notification. If the first transfer ends, the service moves over to the other notification.

## Cancel

The button holds a **PendingIntent**: a sealed letter that Android delivers later in our name. It goes to the service, and the service calls the same `cancelTransfer()` as the button on the screen.

The user can press it just when the transfer has ended. So `cancelTransfer()` first checks whether something is running. Without that, "Sent" would turn into "Cancelled".

## When to ask for the permission

Android 13 and later show notifications only if the user agrees. The app asks **during the first transfer**, when it is clear what the notification is for. The transfer does not wait for the answer.

## New terms

| Term | Meaning |
|---|---|
| **Notification channel** | A kind of notification that the user can turn off in Settings. Ours makes no sound. |
| **PendingIntent** | Allows another program to run one exact action of our app later |
| **`FLAG_IMMUTABLE`** | Nobody can change that action |
| **`conflate`** | A flow keeps only the newest value for a slow collector |

## Interview questions

**1. How do you show progress in a notification without flooding the system?**
Collect a conflated flow and pause after each update. Fast values are dropped, but never the last one.

**2. Why should a PendingIntent be immutable?**
Another app that gets hold of a mutable one could fill in its own data and use our app's rights.

**3. When is the right moment to ask for a permission?**
When the user has just started something that needs it, never at the first start of the app. The app must also work after a "no".

**4. How do you know whether the user is looking at the app?**
Here, by asking Android how important the process is. With the library `lifecycle-process`, `ProcessLifecycleOwner` can do it too. I did not want a new library for one question.

**5. What belongs in shared code, and what in Android code?**
Shared: what happened, and whether the user needs to know. Android: how it looks, and when Android allows it.

## Exercise

Add the speed, such as "4 MB/s", to the notification text. Start with a failing test in `RunningTransfersTest`. Then think: does `running` now change more often?

# Step 4: The Share menu

**What it does:** in the gallery or in Files, choose Share and then Free Setu. The app opens with "Choose a device for the 2 shared files". One tap on a device sends them.

## Read the code in this order

1. `app/shared/src/androidMain/AndroidManifest.xml`: the `intent-filter` that puts the app into the Share menu
2. `share/ShareActivity.kt`: takes the files, opens the app, and closes itself
3. `share/SharedContent.kt`: **the security check**
4. `send/SendController.kt`: `share`, `open` and `openWithShared`
5. `send/SendSection.kt` and `send/SendScreen.kt`: what the user sees

## Why an extra activity without a screen?

Android would open our main screen **inside the other app**, as a second copy. `ShareActivity` instead hands over the files and brings the one Free Setu to the front.

It also passes on the right to read the files, like in step 2: other app → `ShareActivity` → main screen → service.

## The attack

The other app chooses the address of the "file". A malicious app could share this:

```text
file:///data/data/com.manishsubah.freesetu/files/...
```

That is a **private file of Free Setu**. The other app cannot open it, but Free Setu can. If the user sends it without looking closely, it leaves the phone. This is called a **confused deputy**: somebody without rights gets a helper with rights to do the work.

So only `content://` addresses of **other** apps are accepted. Paths and our own addresses are refused.

## Interview questions

**1. What is a confused deputy?**
A program with rights that is tricked into using them for somebody else. A shared `file://` path is a typical example on Android.

**2. How does an app appear in the Share menu?**
With an exported activity and an intent filter for `ACTION_SEND` and `ACTION_SEND_MULTIPLE`, and the file types that it accepts.

**3. What must you assume about data in an intent?**
Everything can be missing, wrong or hostile, because any app can send it.

**4. Why does the state hold the shared files, and not the navigation?**
They wait until the user has chosen a device, also while they pair a new one. They are state of the app, not of one screen.

**5. When are the shared files forgotten?**
When they are sent, when the user presses "Do not send", or when the screen closes for good, because Android then takes back the right to read them.

## Exercise

`isSafeToShare` turns the authority into lower case. Find out why, by removing that part and reading the test that fails.

# Steps 3 and 4: if you know Flutter

| Flutter | Here |
|---|---|
| `flutter_local_notifications` | Android's own `Notification.Builder` |
| `receive_sharing_intent` | `ShareActivity` |
| `permission_handler` | `rememberLauncherForActivityResult` |

The packages call the same Android functions. Knowing these helps when a package does not do what you need.

# Android and desktop

Only Android has steps 3 and 4. The laptop uses the same shared code, but shows neither notifications nor shared files.

# Steps 3 and 4: design choices

| Choice | Instead of | Why |
|---|---|---|
| One notification for each direction | One for both | Each has its own progress and its own Cancel |
| No result while the app is on the screen | Always | The screen already shows it |
| Sending starts with the tap on the device | One more "Send" button | The other device asks anyway, and Cancel is there |
| Shared files wait during another transfer | Queue them | Only one file transfer is sent at a time. A queue is a feature of its own. |

# Steps 3 and 4: what was tested

On the emulator with Android 17:

- Received 3 files: permission question, "2 of 3" with progress, then "Saved 3 files"
- Permission refused: all files arrived, and nothing was shown
- Shared 2 files from Android's Files app, swiped the app away, then accepted on the Mac: identical
- Sent and received at the same time. Nobody answered the sending, so it showed "Nothing was sent", and receiving went on.
- Cancel in the notification: the transfer stopped, and no partial file stayed
- Shares with a private path, our own address, only text, and a wrong type: refused, no crash
- A share without the right to read: "Could not be read", no crash

On Android 10: receiving with the notification, and the Share menu up to the choice of the device.

Unit tests: 16 new ones. I also broke the code in 18 places. One was not noticed, so I improved that test.

**Not tested yet:** the real phone. The complete test of Phase 9 follows there, for all four steps.
