# Phase 7: Many files, both directions

| Step | Status |
|---|---|
| 1. The phone receives | Built, waiting for review |
| 2. The laptop sends | Built, waiting for review |
| 3. Pair any two devices | Built, waiting for review |
| 4. The hard test | Built, waiting for review. Passed on a real phone too |

# Step 1: The phone receives

**What it does:** while Free Setu is open on the phone, a paired device can offer files to it. The phone asks "Test Mac wants to send you 5 files", and saves them in `Downloads/Free Setu`. In this step the laptop app could not send yet, so a small test program played the laptop.

## Read the code in this order

1. `core/domain/.../Files.kt`: `FileSink`. It did not change, and that is the point.
2. `core/storage/src/jvmCommonTest/.../FileSinkContract.kt`: what every `FileSink` promises
3. `core/storage/src/androidMain/.../MediaStoreSink.kt`: how Android keeps those promises. **The most important file of this step.**
4. `core/network/src/androidMain/.../discovery/NsdAnnouncer.kt`: the phone tells the network that it is there
5. `core/network/src/androidMain/.../LocalNetworkAccess.kt` and the first lines of `TlsPeerListener.listen`: wait for the permission
6. `feature/transfer/.../receive/ReceiveViewModel.kt`: from a key to a name
7. `app/shared/src/androidMain/.../di/Dependencies.android.kt`: where the parts are put together

## Most of it was already there

The receiving code from Phase 1 to 4 runs on Android without a change: TLS, the protocol, the hash check, the question. Only three things differ between the two systems, and each one has an interface:

| Interface | Desktop | Android |
|---|---|---|
| `FileSink` | `FolderSink` | `MediaStoreSink` |
| `ServiceAnnouncer` | `JmDnsAnnouncer` | `NsdAnnouncer` |
| The identity | A file only the user can read | A key in Android Keystore |

This is the **open/closed principle** in practice: a new platform adds classes, and the callers stay as they are.

## Saving without a path

On a laptop you open `Downloads/photo.jpg` and write. Since Android 10, an app may not do that. It asks the system, and the system owns the list of files. That list is called **MediaStore**.

```kotlin
val uri = resolver.insert(downloads, details)     // 1. "Please make a file with this name"
resolver.openOutputStream(uri)                    // 2. write into it
resolver.update(uri, IS_PENDING = 0)              // 3. "It is complete"
```

You get a **content URI** such as `content://media/external/downloads/42`, and never a path. The good side: the app needs **no storage permission**, because it can only touch the files that it made.

`IS_PENDING = 1` hides the file from the user and from other apps. So nobody opens half a photo. The desktop does the same with a hidden name that ends in `.part`.

If the transfer fails, `close()` deletes the file. If the phone's battery dies, nobody calls `close()`, and Android deletes the hidden file after a week.

## One set of tests for two classes

`FileSinkContract` is an abstract test class. Both platforms run it:

```kotlin
abstract class FileSinkContract {
    protected abstract val sink: FileSink
    @Test fun neverReplacesAnotherFile() { ... }
}
class FolderSinkTest : FileSinkContract() { ... }        // on the Mac
class MediaStoreSinkTest : FileSinkContract() { ... }    // on a real Android system
```

This is the **Liskov substitution principle** as a test: every `FileSink` must keep the same promises, so callers never need to know which one they have.

The contract does not say how a second `note.txt` is called. The desktop makes `note (2).txt`, Android makes `note (1).txt`. It only says: another name, and the first file is unchanged.

## What the contract found

The test saves 40 files with the same name. Android stopped after 32 with "Failed to build unique file". And the two versions stop at different moments:

| Version | Checks the name when |
|---|---|
| Android 10 | the file is created |
| Android 17 | the file is finished |

My first fix worked on Android 17 and broke Android 10, because giving the name again at the end removed the number that Android had added. Now the name is changed only in a second try, with a random number: `note (482913).txt`. **This is why the tests run on the oldest and the newest version.**

## Who is asking?

`shouldAccept` used to get only the files. Now it gets an `IncomingOffer` with the **key** of the sender:

```kotlin
listener.listen(trustedKeys) { offer ->
    val name = senders.value[offer.sender]
    name != null && askUser(ReceiveQuestion(name, offer.files))
}
```

The name comes from **our** list of paired devices. It does not come from the message, because a sender could write any name there. If the user removes the device at that very moment, there is no name, and the answer is no.

## Waiting for the permission

On Android 17, nobody can reach the phone before the user allows the local network. So `TlsPeerListener` gets a `Flow<Boolean>`:

```kotlin
access.onEach { isAllowed -> if (!isAllowed) send(ListenerEvent.NotAllowed) }.first { it }
```

`first { it }` waits until the first `true`. The laptop passes `flowOf(true)` and goes on at once. The search on the Devices screen waits in the same way, so one button is enough for both.

## A bug in the text field

The test typed the address `10.0.2.2:48722` quickly, and the field showed `10.0:48722.2`. All characters were there, in the wrong order. This came from Phase 6:

```
key press -> view model -> combine -> stateIn -> back to the field, a moment later
```

When two keys come before the first answer is back, the field is set to **old** text, and the cursor jumps. Now the field keeps its own text with `rememberSaveable`, and only reports changes to the view model.

**The rule:** the text of a `TextField` must change in the same moment as the key press. Do not send it through a flow and back.

## New terms

| Term | Meaning |
|---|---|
| **MediaStore** | Android's list of shared files, such as photos and downloads |
| **Content URI** | An address for a file that hides the path. The system checks who may use it. |
| **ContentResolver** | The object with which an app talks to MediaStore |
| **Scoped storage** | The rule since Android 10: an app sees only its own files, unless the user gives it more |
| **`IS_PENDING`** | "Not complete yet, hide it" |
| **MIME type** | The kind of a file, such as `image/jpeg`. With a wrong one, Android changes the name. |
| **Contract test** | One set of tests for all implementations of an interface |

## If you know Flutter

| Flutter | Here |
|---|---|
| `media_store_plus` package | `ContentResolver` and `MediaStore`, directly |
| `path_provider` with `File` | Works only for the app's private folder on Android |
| `TextEditingController` | The field's own `mutableStateOf` |
| `permission_handler` | `checkSelfPermission`, and a flow that waits |

In Flutter, the controller holds the text, so the bug above cannot happen so easily. In Compose, you hold it yourself.

## Android and desktop

| | Android | Desktop |
|---|---|---|
| Hidden while incomplete | `IS_PENDING` | A name like `.1f0c….part` |
| Second file with the same name | `note (1).txt`, made by Android | `note (2).txt`, made by us |
| Receives when | The app is open | The app is open |
| Goodbye when the app is closed | Android sends it | A shutdown hook |

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| MediaStore, `Downloads/Free Setu` | The app's private folder | The user finds the files in every file app, and they stay when the app is removed |
| MediaStore | Asking the user for a folder | No extra question before the first file |
| Let Android number the files | Number them ourselves | The app cannot see files of other apps, so it cannot know which names are taken |
| `NsdManager` for announcing | JmDNS on Android | Already in the system, no library |
| One identity object for sending and receiving | Two | On the first start, both would create a key, and one would be wrong |
| Receive only while the app is open | A background service | That is Phase 9 |

## Test results

Run by Claude on 24 December 2026, on emulators with Android 10 and Android 17. A test program on the Mac sent the files, with the real network code of the app.

| Check | Result |
|---|---|
| 5 files, one with 63 MB, one empty, one named `Ünï 漢字 😀.jpg` | Same SHA-256 on both versions |
| The same names again | New names. The first files are unchanged. |
| Decline | The sender is told, and nothing is saved |
| A device that is not paired | Refused before any question |
| The sender stops in the middle | Complete files stay, no half file is left |
| Turn the phone while the question is open (Android 10) | The question stays |
| App in the background for 25 seconds (Android 10) | The question was there after coming back |
| Permission taken away (Android 17) | Not reachable, and a button to allow it. Works again after the tap. |
| Dark theme with double text size (Android 17) | Nothing is cut off |
| All tests, builds, lint and the iPhone build | Passed |
| 8 rules broken on purpose, in a copy | All 8 noticed |

## Test on a real phone

Run by Claude on 24 December 2026, with a realme RMX3940 (Android 16) and the Mac app on the same Wi-Fi.

| Check | Result |
|---|---|
| The automatic device tests on the phone | 6 for storage and 111 for the network passed |
| The phone finds the waiting Mac by itself | Yes. Same 6 digits on both, paired. |
| Phone to Mac: 4 files, one with 210 MB | Same SHA-256. The Mac asks with the name of the phone. |
| Test program to phone: 4 files, one with 31 MB | Same SHA-256 |
| The Mac app opens and quits | "Nearby" came after 9 to 10 seconds, and went 3 to 6 seconds after quitting |
| The sender vanishes in the middle | The complete file stays, no half file is left |
| The app was in the background for 40 seconds | Not reachable. It receives again right after coming back. |
| **Leaving the app, or the screen turning off, during a transfer** | **The transfer stops after 6 to 7 seconds** |

**Why does it stop?** Android 16 blocks the network of an app that is not on the screen. The phone itself says so: `adb shell dumpsys netpolicy` shows `blocked=APP_BACKGROUND`. The Android 10 emulator did not show this. The solution is a foreground service with a progress notification in the status bar, like a Bluetooth transfer. It is planned for Phase 9, see [PLAN.md](../PLAN.md).

**Speed:** about 2 MB per second. That was the Wi-Fi: 2.4 GHz with a weak signal. Android's own copy tool reached only 1.5 MB per second there.

**Not tested:** Android 11 to 15, Windows, a Wi-Fi that breaks during a transfer, scanning the QR code with this phone, a full disk with a real transfer, and a screen reader.

**Known limits**
- In the background, nothing arrives. The screen turning off counts too, so a long transfer needs the screen to stay on. Phase 9 solves this.
- When Android 10 stops the app, it does not tell the other devices. They can show the phone as nearby for some time, and sending then says "No answer". Android 17 tells them at once. Closing the app with Back works on both.
- On mobile data without Wi-Fi, the phone may not say "not connected to a network", because it does have an address.

## Interview questions

**1. How do you save a file in Downloads on Android 10 and later?**
Insert an entry into `MediaStore.Downloads`, write to the content URI you get, and then set `IS_PENDING` to 0. No storage permission is needed.

**2. What is a content URI, and why not a path?**
It names a file without saying where it is. The system opens it for you and checks your rights each time, so apps do not need access to the whole storage.

**3. How do you test that two implementations of an interface behave the same?**
Write the tests once in an abstract class that uses only the interface. Each implementation has a small subclass that creates it.

**4. Why can a Compose text field lose or mix up characters?**
Its value came back too late, for example through a flow. The field is then set to old text. Its state must be updated directly in `onValueChange`.

**5. The question shows the name of the sender. Where must that name come from?**
From our own saved list, found by the key that TLS has checked. A name inside the message can be anything.

## Your exercise

`FolderSink` and `MediaStoreSink` both promise that a finished file has the name that `finish()` returns. But what if the user deletes the file while it is still being received?

1. Add a test to `FileSinkContract`, or say why it cannot be there.
2. What should `finish()` do, and what does the sender see then?

# Step 2: The laptop sends

**What it does:** the laptop now does everything the phone can do. It finds paired phones on the Wi-Fi, you tap one, choose files in the normal Mac or Windows file window, and the phone asks before it saves them.

## Read the code in this order

1. `core/protocol/.../PairingMessage.kt`: the new `port`
2. `core/network/src/jvmCommonMain/.../pairing/PairingResult.kt`: the laptop saves the address of the phone
3. `core/network/src/jvmMain/.../discovery/JmDnsConnection.kt`: keeps JmDNS alive. Announcing and searching share it.
4. `core/network/src/jvmMain/.../discovery/JmDnsDeviceDiscovery.kt`: finds the phones. **The most important file of this step.**
5. `core/storage/src/jvmMain/.../PathSource.kt`: reads a file on the laptop
6. `app/shared/src/jvmMain/.../DesktopFilePicker.kt`: the file window
7. `app/shared/src/commonMain/.../navigation/AppNavigation.kt`: one app instead of two

## Again, most of it was already there

`TlsFileSender`, `SendViewModel` and `SendScreen` were written for the phone, and run on the laptop without a change in what they do. Only these parts are different on each system:

| Interface | Android | Desktop |
|---|---|---|
| `FilePicker` | The system's file picker | `DesktopFilePicker` |
| `FileSource` | Reads a content URI | `PathSource` |
| `DeviceDiscovery` | `NsdDeviceDiscovery` | `JmDnsDeviceDiscovery` |

## The phone tells its port

When a phone pairs, it already learns where the laptop receives. The laptop did not learn that about the phone. Now the phone sends it:

```kotlin
data class PairRequest(val token: PairingToken, val name: DeviceName, val kind: DeviceKind, val port: Int? = null)
```

- **The phone sends only the port.** The laptop takes the IP address from the connection itself, so a device cannot name the address of somebody else.
- **The port can be missing.** The phone may not be receiving at that moment. It can still pair.
- **Both devices need the new app.** An older laptop app refuses the message, because our reader refuses every field that it does not know. That is strict on purpose, and fine as long as no version has been released.
- **The port is checked.** Everything outside 1 to 65535 is refused.

This address is only a backup. If the search finds the phone, the found address is used.

## Finding phones with JmDNS

JmDNS calls a listener three ways, from its own threads:

```
serviceAdded     "There is something called freesetu-93b25122"   only a name
serviceResolved  "It is at 192.168.31.129, port 48620"           comes several times
serviceRemoved   "It is gone"
```

The class turns that into one `Flow<Nearby>`. A `MutableStateFlow` holds a map, and each call changes the map with `update { }`, which is safe from several threads. As on the phone, only services that prove a **paired** key are shown.

## Three bugs that testing found

**1. The phone that came back from the dead.** With the real phone, "Nearby" stayed after its app was closed. Apple's own tool `dns-sd` proved that the phone did say goodbye. A log of JmDNS showed why:

```
15:26:18 REMOVED  freesetu-73c58562
15:26:18 resolved freesetu-73c58562      <- the same phone, once more
```

JmDNS sent old details **after** the goodbye, and the code added the phone again. Now details are accepted only for a service that is still in the map. No emulator and no test had shown this.

**2. Two file windows.** A double click opened two windows on top of each other. While a file window is open, a flag now ignores more clicks.

**3. A test that passed by luck.** One rule was "forget everything when JmDNS has to start again". With that rule removed, the test still passed 3 times out of 4. The new version plays the network itself and does not depend on timing. It noticed the missing rule 3 times out of 3.

## The file window blocks

```kotlin
EventQueue.invokeLater {
    val paths = showDialog(title)      // does not return until the user has chosen
    ...
}
```

Desktop UI has one thread, the **event dispatch thread**. `FileDialog.isVisible = true` holds the current event until the window closes. Java keeps handling *other* events meanwhile, so the app is not frozen. But the click that opened the window must finish first, and that is what `invokeLater` is for.

## One app instead of two

`DeviceRole` is gone. It said "phones send, laptops receive", and that is no longer true. The only difference left is the pairing button: a phone scans, a laptop shows the code. Step 3 changes that too.

## New terms

| Term | Meaning |
|---|---|
| **Event dispatch thread (EDT)** | The one thread that handles clicks and drawing in Java desktop apps |
| **Modal dialog** | A window that must be closed before the one behind it can be used |
| **AWT** | Java's oldest UI library. Its `FileDialog` is the real window of the system. |
| **Resolve** | Ask where a found service is: address, port and details |
| **Race condition** | The result depends on which of two things happens first |
| **Flaky test** | A test that sometimes passes and sometimes fails with the same code |
| **Backward compatible** | A new version still understands messages of the old one. The other way round is called **forward compatible**. |

## If you know Flutter

| Flutter | Here |
|---|---|
| `file_picker` package | `FilePicker` interface with one class per platform |
| `Platform.isAndroid` checks | Koin gives each platform its own class |
| `StreamController` fed by callbacks | `channelFlow` and `MutableStateFlow` |
| `nsd` or `bonsoir` package | JmDNS on desktop, `NsdManager` on Android |

## Android and desktop

| | Android | Desktop |
|---|---|---|
| Choose files | Another app opens and returns URIs | A window of the system returns paths |
| Search | `NsdManager`, in the system | JmDNS, inside our app |
| When the search breaks | The system repairs it | We check and start it again |

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| `java.awt.FileDialog` | `JFileChooser` | It is the window that the user knows |
| `java.awt.FileDialog` | The FileKit library | About 10 lines, and no library |
| Send the port while pairing | Only the search | Some Wi-Fi networks block the search |
| `JmDnsConnection` used by two classes | A base class | Composition over inheritance |
| At most 50 found services | No limit | Somebody could announce thousands |

## Test results

Run by Claude on 24 December 2026, with the real Mac app and the realme phone (Android 16) on the same Wi-Fi.

| Check | Result |
|---|---|
| Pair from the list with 6 digits | The Mac saved the phone's address and port |
| Mac to phone: 4 files, one empty, one named `Ünï 漢字 😀.jpg` | Same SHA-256 |
| Mac to phone: 210 MB | Same SHA-256, about 36 seconds |
| Phone to Mac: 1 file | Same SHA-256 |
| Cancel in the file window | Nothing is sent |
| Cancel on the Mac during the transfer | Both sides say so. No half file on the phone. |
| Decline on the phone | The Mac says "The other device declined." |
| The phone app is closed, then opened | "No answer", then **Try again** sends the file |
| Double click on **Choose files** | One window |
| Close the phone app | "Nearby" was gone when checked 13 seconds later |
| iPhone simulator | Shows "not available yet", as planned |
| All tests, builds, lint and the iPhone build | Passed |
| Device tests on Android 10 and 17 emulators | Passed |
| 11 rules broken on purpose, in a copy | All 11 noticed |

**Not tested:** Windows, and the search on a laptop with two networks at once. The app was not checked by hand on the Android 10 emulator.

**Known limits**
- After the phone app closes, "Nearby" stays on the laptop for about 5 to 8 seconds. Apple's tool needed 1 to 2.
- The phone must keep the app on the screen. Phase 9 solves this.

## Interview questions

**1. Why may a file dialog not open directly in a Compose click handler?**
It blocks the current event until it closes. Opened with `invokeLater`, the click finishes first, and Compose stays in a clean state.

**2. How do you add a field to a network message without breaking older apps?**
Two things are needed. A default value lets the new app read old messages. For the other direction, the old app must ignore unknown fields, or both sides must first agree on a version. Our reader refuses unknown fields, so after the first release we would need a version number.

**3. Callbacks come from several threads. How do you turn them into safe state?**
Keep an immutable map in a `MutableStateFlow` and change it with `update { }`. It repeats the change if another thread was faster.

**4. How do you test that a test is useful?**
Break the rule on purpose and see whether the test fails. If it passes sometimes, it depends on timing and must be rewritten.

**5. The phone sends its port but not its address. Why?**
The laptop already sees the real address on the connection. An address inside the message could be wrong or point to another computer.

## Your exercise

Today, choosing a folder or a file that the app may not read is refused only when it is opened.

1. Write a test for `DesktopFilePicker` in which one of three chosen files does not exist.
2. Decide what should happen: send the other two, or nothing? Say why.

# Step 3: Pair any two devices

**What it does:** two phones can now pair, and two laptops too. Before, the phone always scanned and the laptop always showed the code. Now there is one button, **Pair a device**, on every device. One device shows a code. The other one scans it, or finds the device in a list and compares 6 digits.

## Read the code in this order

1. `feature/pairing/.../PairDeviceScreen.kt`: the new screen where you choose. **Start here.**
2. `app/shared/src/commonMain/.../navigation/AppNavigation.kt`: `pairingScreens`, which joins the screens
3. `feature/pairing/.../PairingModules.kt`: `pairingModule` for all devices, `scanModule` only for phones
4. `core/network/src/jvmMain/.../discovery/JmDnsSearch.kt`: the search from step 2, now usable for both kinds of service
5. `core/network/src/jvmMain/.../discovery/JmDnsPairingDiscovery.kt`: a few lines that use it
6. `app/shared/src/androidMain/.../di/Dependencies.android.kt` and `app/shared/src/jvmMain/.../di/Dependencies.jvm.kt`: each platform now creates both sides of pairing

## Host and guest, not laptop and phone

| Role | What it does | Before | Now |
|---|---|---|---|
| **Host** | Shows the code and waits for a connection | Always the laptop | Any device |
| **Guest** | Connects to the host | Always the phone | Any device |

The security code from Phase 4 and 5 already worked with these two roles. It never asked "are you a phone?". So the first test I wrote, `anyTwoKindsOfDevicesCanPair`, passed at once. **The message format and the encryption did not change in this step.**

What was missing was everything around it: the phone could not create a host, the laptop could not create a guest or search for one, and the texts said "laptop".

**The lesson:** name things after the *role*, not after who plays it today. A class called `LaptopPairing` would have needed a rewrite.

## What a device can do decides its buttons

```kotlin
PairDeviceScreen(
    onScan: (() -> Unit)?,          // null: no camera scanner
    onShow: ((Int) -> Unit)?,       // null: cannot receive
)
```

The screen does not ask "is this Android?". It gets an action, or `null`. So a laptop has two buttons, a phone has three, and the screen has no platform check. This is a small form of **capability-based** design.

## One search, two users

`JmDnsDeviceDiscovery` from step 2 could only look for paired devices. The list of waiting devices needs the same search with another service type. The shared part moved into its own class:

```kotlin
class JmDnsDeviceDiscovery(private val dns: JmDnsSearch) : DeviceDiscovery {
    override fun nearby(keys) = dns.search(RECEIVER_TYPE) { Nearby.Found(findReceivers(it, keys)) }
}
class JmDnsPairingDiscovery(private val dns: JmDnsSearch) : PairingDiscovery {
    override fun waitingDevices() = dns.search(PAIRING_TYPE) { WaitingDevices.Found(findWaitingDevices(it)) }
}
```

This is **composition over inheritance**: both *have* a search. Neither *is* one. With a base class, both would be tied to its constructor and its protected functions.

## The phone must be reachable first

A device that shows a code waits for a connection. On Android 17 nobody can connect before the user allows the local network. So the button does three things in order:

1. Ask for the permission. If refused, say what to do.
2. Wait until the receiver has a port. The host sends it to the guest after pairing, so the guest can send files later.
3. Only then open the code.

## The code must fit the screen

On a phone turned sideways, the lower part of the QR code was cut off. A cut code cannot be scanned. Two limits solve it:

```kotlin
.keepScreenOn()
.widthIn(max = min(MaxCodeSize, windowHeight * 0.5f))
.aspectRatio(1f)
```

`keepScreenOn()` stops the phone from going dark while the other person is still opening the app. Android gives the screen back as soon as the code is gone.

## New terms

| Term | Meaning |
|---|---|
| **Host** | The device that waits for a connection |
| **Guest** | The device that connects |
| **Role** | What something does in one conversation. The same device can be host today and guest tomorrow. |
| **Capability** | What a device can do, such as scanning. Better to ask for this than for its name. |
| **Wake lock** | A request to Android to keep the screen or processor on |
| **Aspect ratio** | Width divided by height. A QR code always needs 1. |

## If you know Flutter

| Flutter | Here |
|---|---|
| `if (onScan != null) FilledButton(...)` | The same idea, with a nullable lambda |
| `AspectRatio` with `ConstrainedBox` | `Modifier.aspectRatio(1f).widthIn(max = …)` |
| `MediaQuery.sizeOf(context)` | `LocalWindowInfo.current.containerDpSize` |
| `wakelock_plus` package | `Modifier.keepScreenOn()`, built in |

## Android and desktop

| | Android | Desktop |
|---|---|---|
| Scan a code | Yes | No, so the button is not there |
| Show a code | Yes, after the permission | Yes, and it is the main button |
| Find a device | `NsdPairingDiscovery` | `JmDnsPairingDiscovery` |

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| One screen to choose from | Guess who shows the code | Two phones look the same to the app |
| No scanner on laptops | Read codes with the webcam | It needs a new library, and the list with 6 digits works |
| Nullable actions | `if (isAndroid)` | The screen stays free of platform checks |
| Two Koin modules | One for all | A laptop does not have a scanner to give to `ScanCodeViewModel` |

## Test results

Run by Claude on 24 December 2026, with the realme phone (Android 16), an Android 17 emulator, and two copies of the Mac app with separate data on one Mac.

| Check | Result |
|---|---|
| Phone to phone: the real phone shows, the emulator scans | Paired |
| Phone to phone: from the list | Same 6 digits, paired |
| Emulator to phone: 2 files, 34 MB | Same SHA-256 |
| Laptop to laptop: from the list | Same 6 digits, paired. The new one appeared in a list that was already open. |
| Laptop to laptop: 3 MB one way, 31 MB the other way | Same SHA-256 |
| Laptop shows, phone scans | Paired |
| Laptop finds the phone, and the phone says **It is different** | Neither saved the other |
| Refuse the network permission (Android 17), then allow it | A message first, then the code |
| Dark theme, double text size, phone turned sideways | The code is complete, after the fix above |
| The screen stays on | Only while the code is visible |
| Show a code on Android 10 | Opens and fits |
| iPhone simulator | Opens. Still shows that sharing is not available yet. |
| All tests, builds, lint and the iPhone build | Passed |
| Device tests on Android 10 and 17 emulators | 120 passed on each |
| 7 rules broken on purpose, in a copy | All 7 noticed |

**Not tested:** Windows, two real phones, two separate laptops, and the camera of the real phone. Sending *to* the emulator is not possible, because it sits behind its own small network. Typing an address was not repeated in this step.

**Known limits**
- The waiting device is sometimes missing from the emulator's list on the first try. Once it had to be opened again. Apple's `dns-sd` tool saw the phone's announcement at the same moment, and the Mac app found it every time, so the emulator is the likely cause. A typed address works as a backup.
- Two laptops with the same name look the same in the list. The IP address below the name tells them apart before pairing, but not on the Devices screen.

## Interview questions

**1. Why call the roles host and guest, and not server and phone?**
A role describes what a side does in the conversation. Any device can play it, so the code did not change when phones began to pair with phones.

**2. How do you show different buttons per platform without `if (isAndroid)` in the UI?**
Pass the action in, and pass `null` when the platform cannot do it. The composable only checks for `null`, and it can be tested or previewed with any mix.

**3. Two classes need the same search code. Base class or composition?**
Composition. Each class receives the search in its constructor. They stay small, and a test can replace the search.

**4. The QR code has a port. Why does the host send another port after pairing?**
The port in the code is only for pairing, and closes after it. The other one receives files. The guest saves it, so it can send later even when the network blocks the search.

**5. Two phones show the same 6 digits. What does that prove?**
That both calculated the code from the same two keys, so nobody sits between them. If somebody does, the two sides see different digits, except for a chance of one in a million.

## Your exercise

Two laptops with the same name look the same on the Devices screen.

1. Write down two ways to tell them apart, and one problem with each.
2. Build one of them in `DevicesViewModel`, with the test first.

# Step 4: The hard test

**What it does:** this step adds almost no feature. It sends 501 files in each direction at the same moment, sends the same names again, and fixes what breaks. Three things were not good enough.

| Found | Fix |
|---|---|
| "Preparing…" took about 28 seconds for 501 files on the emulator, and Cancel had to wait for it | Open 8 files at the same time, and stop between files |
| The laptop refused a file when 1000 names like `photo (2).jpg` were taken | Count to 100, then use a random number |
| After accepting files while sending, nothing on the screen showed that the sending goes on | The Devices screen shows both directions |

## Read the code in this order

1. `core/network/src/jvmCommonTest/.../transfer/FileTransferTest.kt`: `manyFilesAreOpenedQuickly`, `cancellingWhileFilesAreOpenedStopsSoon` and `bothDevicesCanSendAtTheSameTime`. **Start here:** the tests say what the step is about.
2. `core/network/src/jvmCommonMain/.../transfer/OutgoingTransfer.kt`: `prepare`, at the bottom
3. `core/storage/src/jvmMain/.../FolderSink.kt`: `possibleNames`
4. `core/storage/src/jvmCommonMain/.../RandomNumber.kt`: now shared by Android and desktop
5. `feature/transfer/.../send/SendSection.kt`: the running transfer on the Devices screen

## Waiting is not working

The offer needs the name and size of every file, so each file is opened once before anything is sent. On Android that means asking another app, and the answer takes about 50 milliseconds or more. One after the other, 500 files need half a minute. The processor is mostly *waiting*, so several questions can be open at once:

```kotlin
val limit = Semaphore(FILES_OPENED_AT_ONCE)       // 8
val items = coroutineScope {
    files.map { async { limit.withPermit { inspect(it) } } }.awaitAll()
}
```

- `async` starts one coroutine for each file.
- `Semaphore(8)` lets only 8 of them through. The others wait without blocking a thread.
- `awaitAll` returns the results **in the order of the list**, not in the order in which they finished.
- `coroutineScope` ends only when all of them have ended. If the user cancels, those that have not started never do. This is **structured concurrency**.

**Why 8 and not 500?** Every open file uses a file descriptor and blocks a thread, and Android answers only some questions at once. More questions would mostly make a longer queue.

**The measurement:** 57 and 65 seconds one by one, 29 and 36 seconds with 8, on a busy emulator. So it is about twice as fast, not 8 times: Android's file service answers only some questions at the same time. A real phone with Android 16 needed less than 6 seconds for all 501 files.

## A constructor cannot wait

Before, the class opened the files while it was being created. A constructor cannot be `suspend`, so it can neither wait for coroutines nor be cancelled. The work moved into a factory function, and the constructor became private:

```kotlin
internal class OutgoingTransfer private constructor(private val items: List<Item>, …) {
    companion object {
        suspend fun prepare(files: List<FileSource>, …): OutgoingTransfer
    }
}
```

An `OutgoingTransfer` that exists is now always ready. Dart has the same rule: a constructor cannot be `async`, so people write `static Future<X> create()`.

## Finding a free name

`photo.jpg` is taken, so try `photo (2).jpg`, then `(3)`. For the 1000th file with one name, that is 1000 tries, and for all of them together about half a million. After 100 tries, a random number from 100000 to 999999 is almost always free at once.

```kotlin
private fun possibleNames() = sequence {
    yield(name)
    for (number in 2..COUNTED_NAMES) yield(name.numbered(number))
    repeat(RANDOM_NAMES) { yield(name.withRandomNumber()) }
}
```

`sequence` is **lazy**: it makes the next name only when somebody asks for it. Usually the first one is free, and the rest is never created. It is Dart's `sync*`.

`Files.createFile` checks and creates in **one** step. "Is it free?" followed by "create it" would leave a gap in which another transfer takes the name.

## Both directions at once

This worked at the first try, because sending and receiving share nothing that changes: each has its own connection, its own buffers and its own view model. Only the receiver has a lock, since it asks the user about one offer at a time.

## New terms

| Term | Meaning |
|---|---|
| **Semaphore** | A counter that lets only N coroutines in at the same time |
| **Mutex** | A semaphore for one |
| **I/O-bound** | The time goes into waiting, so doing more at once helps |
| **CPU-bound** | The time goes into calculating, so more than one task per core does not help |
| **File descriptor** | The number that the system gives an open file. Each app may have only so many. |
| **Factory function** | A function that creates an object, used when a constructor is not enough |
| **Race condition** | The result depends on who is faster |
| **Lazy** | Calculated only when it is needed |

## If you know Flutter

| Flutter | Here |
|---|---|
| `Future.wait(files.map(inspect))` | `files.map { async { inspect(it) } }.awaitAll()` |
| `Pool(8)` from `package:pool` | `Semaphore(8)` |
| `Iterable<String> names() sync* { yield … }` | `sequence { yield(…) }` |
| `static Future<X> create()` | `suspend fun prepare()` in the `companion object` |
| A `Future` cannot be cancelled | Cancelling the scope cancels everything in it |

## Android and desktop

| | Android | Desktop |
|---|---|---|
| Open a file | Ask another app, about 50 ms or more | Open a path, far below 1 ms |
| Save a small file | Four calls to MediaStore, about 80 ms | Write and rename |
| Second file with the same name | Android often picks `photo (1).jpg` | `photo (2).jpg` |
| Names run out | After a few tries, a random number | After 100, a random number |

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| 8 at once | All at once | Limited file descriptors, and a queue is not faster |
| Measure first | Guess | It showed twice as fast, where I expected more |
| A random number after 100 | Remember the last number | Nothing to store, and safe with two transfers |
| The status on the Devices screen | Force the user back to the send screen | They may want to watch both directions |

## Test results

Run by Claude on 24 December 2026: the Mac app and an Android 17 emulator. A small test program, built from the same code, played the second laptop that sends to the emulator. Each direction had 500 small files and one of 400 MB. The files had names with spaces, umlauts, Chinese characters and an emoji, one had no extension, and one was empty.

| Check | Result |
|---|---|
| 501 files each way at the same time | All 1002 have the same SHA-256. About 3 minutes. |
| The same again, so every name is taken | All arrived again with new names. Nothing was replaced. About 5 minutes, with other tests running on the same Mac. |
| One file of 5 GB, over the 4 GB limit of 32-bit numbers (code only, without the window) | Same content, 11 seconds, and never more than 165 MB of memory |
| Cancel after 87 of 501 files | The 87 stay, no half file is left, and both sides say what happened |
| 501 files in the question and in the result list | Opens at once |
| Dark theme and double text size while sending | Readable |
| All tests, builds and lint | Passed |
| Device tests on Android 10 and 17 emulators | 123 passed on each |
| 4 rules broken on purpose, in a copy | All 4 noticed |

**On the real phone** (realme, Android 16, over Wi-Fi at 2.4 GHz), with the same two programs on the Mac:

| Check | Result |
|---|---|
| Open 501 files before sending | Less than 6 seconds |
| 501 files each way at the same time, 830 MB together | All 1002 have the same name and SHA-256. Less than 5 minutes, although the Wi-Fi lost some packets. |
| 197 files whose names are taken | Saved with new names such as `hard-001 (1).pdf`, nothing was replaced |

The first try to pair failed with "No answer". The phone was losing 80% of its packets on the way to the router at that moment, so the app was right. A minute later it worked.

**Not tested:** Windows, two separate laptops, and the new status on the Devices screen with double text size.

**Known limits**
- Many small files are slow on Android: about 3 to 5 files per second on the emulator, and about 9 on the real phone. The time goes into Android's list of files, not into the network.
- If the sender cancels while the other device is still asking, the question stays open for up to 2 minutes, and a new offer gets "busy". Planned for Phase 8.

## Interview questions

**1. 500 files take 50 ms each to open. How do you make it faster?**
The time is spent waiting, so I open several at once with `async` and limit them with a `Semaphore`. Then I measure, because the other side may not answer in parallel.

**2. Why not start all 500 at the same time?**
Each one uses a file descriptor and a thread while it is blocked. The limit protects both, and past a certain number there is no gain.

**3. Does `awaitAll` keep the order?**
Yes, the order of the list. That matters here: the receiver knows files only by their position in the offer.

**4. Why is "check if the name is free, then create the file" wrong?**
Another transfer can take the name between the two steps. `Files.createFile` does both in one step, and fails if the name is taken.

**5. Why a private constructor with a `suspend` factory function?**
A constructor cannot suspend. With the factory, slow work can be cancelled, and nobody can hold an object that is only half ready.

## Your exercise

Change `FILES_OPENED_AT_ONCE` to 1, then to 100, and run `manyFilesAreOpenedQuickly`.

1. Print the time for each.
2. Why does 100 not bring 100 times the speed? Hint: look at how many threads `Dispatchers.IO` has.
