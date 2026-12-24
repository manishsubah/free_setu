# Phase 4: Device identity and QR pairing

| Step | Status |
|---|---|
| 1. Saved key: the laptop keeps its identity | Done |
| 2. Paired devices: a database of devices that may connect | Done |
| 3. Pairing rules: messages, a one-time code, and a connection that can only pair | Done |
| 4. Screens: QR code, scanner, and sending to a paired device | Done |

# Step 1: Saved key

**What it does:** the laptop keeps the same key after a restart, so a phone can recognise it. Before, it made a new key every time it started. The phone's key was already saved in Android Keystore.

On the screen nothing new appears. You notice it when you restart the laptop app: the phone does not ask about the laptop's key again.

## Read the code in this order

1. `core/network/src/jvmMain/.../tls/SavedIdentity.kt`: **start here.** Load the key, or create and save it.
2. `core/network/src/jvmTest/.../tls/SavedIdentityTest.kt`: restart, permissions and damage
3. `core/storage/src/jvmMain/.../AppDataFolder.kt`: where each system keeps app data
4. `app/shared/src/jvmMain/.../di/Dependencies.jvm.kt`: the one line that connects them
5. `core/network/src/androidMain/.../tls/AndroidKeystoreIdentity.kt`: the phone's side, from Phase 1, to compare
6. `app/androidApp/src/main/res/xml/data_extraction_rules.xml`: nothing leaves the phone in a backup

## What a device identity is

A device has two keys that belong together:

- The **private key** never leaves the device. It proves "this is really me".
- The **public key** can be shown to everyone. Others use it to check that proof.

The SHA-256 of the public key is the fingerprint you see on the screen. Whoever has the private key **is** that device. So it must be saved, and nobody else may read it.

## Android and desktop

| | Android | Laptop |
|---|---|---|
| Where | Android Keystore | `identity.p12` in the app's data folder |
| Can the app read the private key? | No. It asks the Keystore to sign. | Yes |
| Protection | Often a separate chip | Only your user account may read the file |
| Can it be copied? | No | Yes, by a program that runs as you |

The laptop's folder:

| System | Folder |
|---|---|
| Mac | `~/Library/Application Support/Free Setu` |
| Windows | `%LOCALAPPDATA%\Free Setu` |
| Linux | `~/.local/share/Free Setu` |

**The honest limit:** a harmful program that runs under your account can read the laptop's key. The same is true for SSH keys in `~/.ssh`. The system's password store would be stronger, but it needs different native code on each system.

## What happens when something goes wrong

| Problem | What the app does | Why |
|---|---|---|
| No file yet | Creates a key | First start |
| The file is damaged | Keeps it as `identity.p12.damaged` and creates a new key | The app still works. Phones refuse the new key until they pair again. |
| The file cannot be read | Shows an error, changes nothing | It may be temporary. Replacing a good key would end all pairings. |
| The power fails while saving | Nothing half-written remains under the real name | A temporary file is written first and then renamed |

## New terms

| Term | Meaning |
|---|---|
| **PKCS#12 (`.p12`)** | A standard file format for a private key and its certificate |
| **Keystore** | A place for keys. Android's never gives the private key to the app. |
| **File permissions** | Who may read or change a file. `rw-------` means only the owner. |
| **Atomic** | It happens completely or not at all. Renaming a file is atomic. |
| **Roaming folder** | A Windows folder that is copied to other computers. We avoid it for the key. |

## If you know Flutter

| Flutter | Here |
|---|---|
| `flutter_secure_storage` on Android | Android Keystore, used directly |
| `path_provider`: `getApplicationSupportDirectory()` | `appDataFolder()` |
| `File.writeAsBytes`, then `rename` | `Files.createTempFile`, then `Files.move(…, ATOMIC_MOVE)` |

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| No password on the file | A password inside the app | Anyone could look it up in the app. It would only look safe. |
| File permissions | The system's password store | It needs native code for each system. It can replace this file later without changing other code. |
| `appDataFolder` gets the system name as a parameter | Reading it inside the function | The Windows path can be tested on a Mac |
| Android backup is off | Leaving it on | A new phone would get the list of paired laptops without the key |

**SOLID used**
- **Single responsibility:** one function finds the folder, and another saves the key.
- **Dependency inversion:** `TlsPeerListener` receives a function that gives an identity. It did not change at all in this step.

## Test results

Run by Claude on 23 December 2026.

| Check | Result |
|---|---|
| Network tests | 54 passed on the Mac, 44 on the Android 17 emulator |
| Storage tests | 8 passed |
| All other tests, builds and lint | Passed |
| Protections removed on purpose, in a copy | 7 of 7 noticed in the end |
| Real apps: restart the laptop | The phone recognised it and connected. The file did not change. |
| Real file on the Mac | Folder `rwx------`, file `rw-------` |
| Android | The installed app is no longer marked as allowed for backup |

At first one removed protection was not noticed, and it was the most important one: "a file that cannot be read is never replaced". The test used a folder in place of the file, and the system refuses to overwrite a folder anyway. The test now locks a real key file.

**Not tested:** Windows and Linux. On Windows we rely on the protection that the user's own app folder already has. Moving to a new phone was not tried either.

## Interview questions

**1. Where do you store a private key on Android, and why there?**
In Android Keystore. The app can ask it to sign, but can never read the key, so the key cannot be copied, not even by the app.

**2. Why is a password in the source code no protection?**
Everyone who has the app can find it. Real protection comes from the system: permissions, a key store, or a password that the user types.

**3. How do you write a file so that a crash cannot damage it?**
Write a temporary file in the same folder, force it to the disk, and rename it. The rename is atomic, so readers see the old file or the new one, never half.

**4. Why treat "damaged" and "cannot read" differently?**
Damaged is permanent, so a new key is the only way forward. "Cannot read" may pass, and replacing the key would destroy something that is still good.

**5. What is wrong with backing up an app that uses Keystore keys?**
The data is restored but the key is not. The app on the new phone then has data that no longer works.

## Your exercise

Show the user when the key was replaced.

1. Write a test first: after a damaged file, a new function `wasIdentityReplaced(file)` returns true. After a normal start it returns false.
2. Implement it in `SavedIdentity.kt` with one line. What does the app leave behind that you can look for?
3. How long would it stay true? Is that what you want?

# Step 2: Paired devices

**What it does:** both apps keep a list of paired devices in a database. A phone on the laptop's list connects without a question, also after a restart. The Devices screen shows the real list instead of samples.

**What is still missing:** no screen can add a device yet. Steps 3 and 4 do that. The phone only shows its list; from step 4 you tap a laptop in it.

## Read the code in this order

1. `core/domain/.../PairedDevices.kt`: what a paired device is, and the interface. No Room here.
2. `core/storage/src/commonMain/.../AppDatabase.kt`: the table, the queries and the database
3. `core/storage/src/commonMain/.../RoomPairedDevices.kt`: turns table rows into domain objects
4. `core/storage/src/jvmMain/.../SavedPairedDevices.jvm.kt` and `src/androidMain/.../SavedPairedDevices.android.kt`: where the file is. This is the only difference between the platforms.
5. `feature/transfer/.../receive/ReceiveViewModel.kt`: `onPairedKeys` decides who may connect (`isTrusted` until Phase 5)
6. `feature/devices/.../DevicesViewModel.kt`: shows the list

## How Room works

You write three things, and Room writes the rest while the project builds:

| You write | It means |
|---|---|
| `@Entity` | One table. Each property is a column. |
| `@Dao` | The queries. Room checks the SQL at build time, so a wrong column name does not compile. |
| `@Database` | Joins the tables and has a version number |

A query that returns a `Flow` stays connected. When the table changes, it sends the new list by itself:

```
save(device) -> table changes -> Flow sends the new list -> StateFlow -> the screen
                                                         \-> who is trusted
```

Nobody has to remember to refresh. Later, removing a device will end its trust at once, for new connections.

## Who may connect

A phone is trusted when its **key** is on the list. Its name does not count, because any device can use any name.

| Situation | What happens | Why |
|---|---|---|
| The list is still loading | The laptop does not listen yet | A paired phone would be treated as a stranger |
| The key is on the list | It connects without a question | |
| The key is not on the list | The user compares the keys, as before. Since Phase 5 it is refused without a question. | |
| The list cannot be read | Nobody is trusted automatically | When unsure, a security check must say no. This is called **fail closed**. |

## New terms

| Term | Meaning |
|---|---|
| **SQLite** | A small database in one file, inside the app |
| **Room** | A library that writes the SQLite code for you |
| **DAO** | Data Access Object: the interface with the queries |
| **KSP** | A tool that reads your code during the build and writes more code. Room uses it. |
| **Upsert** | Insert, or update when the key already exists |
| **Primary key** | The column that identifies a row. Here it is the device's key. |
| **Schema file** | `core/storage/schemas/…/1.json`: what the table looked like in version 1. Commit it. It holds no user data. |
| **Migration** | Code that changes an old database into a new version without losing data |

## If you know Flutter

| Flutter | Here |
|---|---|
| `drift` | Room |
| `build_runner` | KSP, but it runs in every build by itself |
| `watch()` in drift | A query that returns a `Flow` |
| `StreamBuilder` | `collectAsStateWithLifecycle()` |

## Android and desktop

| | Android | Laptop |
|---|---|---|
| Folder | The app's private `databases` folder | The app's data folder, closed to other users |
| Needs | A `Context` to find it. The app class gives it to Koin. | Nothing |
| SQLite | Bundled with the app | Bundled with the app |

Android has its own SQLite, but every Android version has a different one. The bundled one is the same everywhere.

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| A separate table row and domain class | One class for both | The domain must not know Room. The table can change without touching the screens. |
| The device's key as primary key | A number, or the name | Pairing again updates the row, and a stranger with the same name gets another row |
| Listen after the list has loaded | Listen at once | See the table above |
| The view model watches the list | Asking the database at every connection | The check runs in the middle of the TLS handshake, which cannot wait for a suspend function |
| Room 3 | Room 2.8 | Room 3 is the current line for KMP. Its packages are called `androidx.room3`. |

**SOLID used**
- **Dependency inversion:** both view models know `PairedDevices`, not Room. The tests use a small fake.
- **Single responsibility:** `RoomPairedDevices` only stores. Deciding who is trusted happens in the view model.

`SampleDeviceDiscovery` and `DeviceDiscovery` are gone, because nothing used them any more. Phase 6 brings a real search.

## Test results

Run by Claude on 23 December 2026.

| Check | Result |
|---|---|
| Storage tests, with a real database file | 14 passed on the Mac |
| Receive view model | 12 passed on each of 3 platforms |
| Network tests | 54 passed on the Mac, 44 on the Android 17 emulator |
| All other tests, builds and lint | Passed |
| Rules broken on purpose, in a copy | 9 of 9 noticed |
| Real apps: a phone that is not on the list | Not accepted until the user allows it |
| Real apps: a phone on the list, after restarting the laptop app | Connected without a question |
| Real apps: a damaged database | An error with "Try again". The phone on the old list was not trusted. |
| iPhone app | Builds with Room and starts |

For the real apps, Claude wrote the test devices into the databases by hand, because pairing does not exist yet.

**Known gap, solved in step 3:** a damaged database stayed damaged. The app was still usable, but could not remember devices until the file was deleted by hand.

**Not tested:** the database code has no automatic test on Android; it was only used in the real app. Windows was not tried.

## Interview questions

**1. What does Room do that plain SQLite does not?**
It checks the SQL while building, turns rows into objects, and offers queries as `Flow`.

**2. How does the screen know that the table changed?**
The query returns a `Flow`. Room runs it again after each change in that table and sends the new result.

**3. Why have both `PairedDeviceRow` and `PairedDevice`?**
The first follows the table, the second follows the app's rules. The domain stays free of Room, and either can change alone.

**4. What does "fail closed" mean?**
When a security check cannot get its data, it refuses. Here a list that cannot be read means that nobody is trusted.

**5. What do you do when a table needs a new column?**
Raise the version, write a migration, and test it with the saved schema files. Without a migration the app cannot open the old database.

## Your exercise

Show how many devices are paired, for example "2 paired devices", above the list.

1. Write a test for `DevicesUiState.Paired` with two devices.
2. Do you need a new query, or is the number already in the state?
3. Use a plural resource. Look at how `feature/transfer` does it for files.

# Step 3: Pairing rules

**What it does:** two devices can now pair over the network: a QR text, a secret that works once, a question for the user, and both sides save each other. This step has no screens. Step 4 adds them.

## Read the code in this order

1. `core/domain/.../PairingInvitation.kt`: what is inside the QR code
2. `core/domain/.../Pairing.kt`: the two roles. The **host** shows the code, and the **guest** scans it.
3. `core/domain/.../DeviceName.kt`: cleans a name from another device
4. `core/protocol/.../PairingMessage.kt` and `PairingCodec.kt`: the three messages
5. `core/network/.../pairing/OneTimeCode.kt`: the secret that opens the door once
6. `core/network/.../pairing/TlsPairingHost.kt`: the laptop's side. **The most important file of this step.**
7. `core/network/.../pairing/TlsPairingGuest.kt`: the phone's side
8. `core/network/src/jvmCommonTest/.../pairing/PairingTest.kt`: every attack as a test
9. `core/storage/src/jvmCommonMain/.../DamagedDatabase.kt`: the repair from step 2

## The problem

To check a key, you must know it. But at the first meeting nobody knows the other's key. The QR code solves this, because your eyes and the camera carry the first message. An attacker on the Wi-Fi cannot change what is on your laptop's screen.

## How it works

```
 laptop                                         phone
 opens a new port, makes a secret
 shows the QR code         ---- camera ---->    reads address, key and secret
                           <---- TLS -------    connects, checks the laptop's key
                           <-- PairRequest --   secret, "Pixel 10", phone
 is the secret right and unused?
 "Pair with Pixel 10?"  -> user says yes
 saves the phone
                           -- PairAccepted -->  saves the laptop
 closes the port
```

Each side proves something different:

| Question | Proof |
|---|---|
| Is this really my laptop? | Its key is the one in the QR code |
| Has this phone seen my screen? | It knows the secret |
| Which phone is it, from now on? | The key it used in the TLS connection |

The QR code is text: `freesetu|1|addresses|key|secret`. The `1` is the version of the format.

## The rules, and the attack behind each one

| Rule | Without it |
|---|---|
| The phone checks the key **before** it sends the secret | A fake laptop at the same address learns the secret |
| The secret works once | Someone who photographed the screen could pair later |
| It ends after 2 minutes, and the port closes | An old photo stays useful |
| A wrong secret does **not** end the code | Anyone on the Wi-Fi could stop every pairing |
| Wrong, old and used give the same answer | The answer would help an attacker to guess |
| The user is asked only after the right secret | Strangers could flood the user with questions |
| The laptop saves first, then answers | The phone could believe in a pairing that the laptop does not know |
| The whole request must arrive in 10 seconds | Slow devices could take all places |
| Names are cleaned and cut to 40 characters | A name could add a line such as "Allowed by Free Setu" |

## A connection that can only pair

This port must accept unknown keys. So it must be unable to do anything else:

- It is a **different port**, open only while the QR code is shown.
- `PairingMessage` and `Message` are different types, and each has its own codec. Code for pairing cannot even name a file message, because it would not compile.

Compare this with an `if (isPaired)` before each action. One forgotten `if` would be a hole. **Make wrong states impossible, instead of checking for them.**

## New terms

| Term | Meaning |
|---|---|
| **Token** | A random secret that allows one thing. Ours has 128 bits, which nobody can guess. |
| **Out of band** | A message that travels another way than the network. Here it is the camera. |
| **Man in the middle** | An attacker between two devices who pretends to be each of them |
| **Trust on first use** | Accepting the first key without a check. We avoid this. |
| **Compare and set** | Changes a value only if it still has the expected one, in one step. Two threads can never both win. |
| **Constant-time comparison** | Takes equally long for every wrong input, so the time gives nothing away |
| **Ephemeral port** | A free port that the system picks. We ask for port 0 to get one. |

## If you know Flutter

| Flutter / Dart | Here |
|---|---|
| `Random.secure()` | `SecureRandom` |
| One isolate, so no two checks at the same moment | Several threads, so `AtomicBoolean` is needed |
| `async*` with `yield` | `channelFlow` with `send` |
| `Future.timeout` | `withTimeoutOrNull`, which also cancels the work |

## Android and desktop

The code is the same on both, in `jvmCommonMain`. Only the private key differs: Android Keystore on the phone, a file on the laptop. The tests run on both.

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| A separate port | The normal port with a "pairing mode" | A mistake in the mode could let files in |
| The secret in the QR code | Only the key | The laptop could not tell who has seen the screen |
| `Flow` for the host, `suspend` for the guest | The same for both | The host has several things to report. The guest has one result. |
| The classes that pair also save | Saving in the view model | The order is a security rule, so it belongs to the protocol |
| `save` returns `false` when it fails | Throwing an exception | The caller must handle it, and the domain has no database exception |
| Damaged database is renamed | Deleted | Nothing is destroyed. The same as for the key in step 1. |

**SOLID used**
- **Single responsibility:** `OneTimeCode` only decides if a secret is valid. It knows no network, and the timer is in the host.
- **Interface segregation:** `PairingHost` and `PairingGuest` are separate, because a device needs only one of them.
- **Dependency inversion:** the host receives `PairedDevices` and a function that finds addresses. Tests replace both.

## Test results

Run by Claude on 23 December 2026.

| Check | Result |
|---|---|
| Pairing over real TLS | 18 passed on the Mac and on the Android 17 emulator. 5 repeats on the Mac were stable. |
| All network tests | 72 passed on the Mac, 62 on the emulator |
| QR text, names and messages | Passed on each platform where they run |
| Storage tests | 15 passed |
| All other tests, builds, lint and the iPhone build | Passed |
| Protections removed on purpose, in a copy | 16 of 16 noticed in the end |
| Real Android app with a damaged database | Starts with an empty list, and keeps the old file |

One removed protection was not noticed at first. The test for a slow device sent wrong bytes, so the connection ended for another reason. Now it sends a correct start and then one byte at a time.

**Not tested in this step:** pairing between the two real apps, which came in step 4. Windows was not tried.

**Honest limits**
- Someone who can see your laptop's screen can scan the code before you do. The laptop then asks about *their* phone, and they can call it "Pixel 10". Your own phone would say that the code is not valid. In that case, do not press yes.
- If the phone leaves while the laptop asks, and you press yes, only the laptop remembers the pairing. Pairing again repairs it.
- After a damaged database, the list is empty without an explanation.

## Interview questions

**1. How do two devices trust each other at the first meeting?**
They need one message that an attacker cannot change. Here it is the QR code: it carries the laptop's key and a secret.

**2. The laptop accepts every key on the pairing port. Why is that safe?**
The port exists only while the code is shown, and it understands only pairing. Without the secret and the user's yes, nothing is saved.

**3. Why `compareAndSet` instead of `if (!used) used = true`?**
Two threads can both read `false` before one of them writes. `compareAndSet` checks and changes in one step.

**4. Why must a wrong secret not close the code?**
It would be a simple way to stop every pairing. With 128 random bits, guessing is hopeless anyway.

**5. What does "make invalid states unrepresentable" mean?**
Use types so that wrong code does not compile. Here a pairing connection has no type for a file.

## Your exercise

Let the phone tell the user when the QR code belongs to a newer version of the app.

1. `fromQrText` returns `null` for version `2`, the same as for a web link. Write a test that expects a different result.
2. Which type fits: another `null`, a Boolean, or a sealed result with `Valid`, `NewerVersion` and `Unknown`?
3. What must stay true for a text such as `freesetu|999999999999|…`?

# Step 4: Screens

**What it does:** the laptop shows a QR code, the phone scans it, and from then on you tap the laptop to send files. You pair once. Both apps remember it after a restart.

## Read the code in this order

1. `feature/pairing/.../show/ShowCodeViewModel.kt`: turns the events from step 3 into screen states
2. `feature/pairing/.../show/ShowCodeScreen.kt`: one `when`, one block for each state
3. `feature/pairing/.../scan/CodeScanner.kt`: a small interface for the camera
4. `app/shared/src/androidMain/.../GoogleCodeScanner.kt`: the real scanner behind it
5. `feature/pairing/.../scan/ScanCodeViewModel.kt`: scan, check, pair
6. `feature/transfer/.../send/SendViewModel.kt`: sending, now apart from connecting
7. `app/shared/.../navigation/AppNavigation.kt`: joins the features. **Start here if you feel lost.**

## How it fits together

```
Devices screen ── "Pair a phone" ──> ShowCodeScreen(receivingPort)       laptop
Devices screen ── "Pair with a laptop" ──> ScanCodeScreen                phone
Devices screen ── tap a laptop ──> SendScreen(target)                    phone
```

`feature/devices` knows nothing about sending. It only reports "this device was tapped". `AppNavigation` decides what happens next. That is how features work together without depending on each other.

## A callback turned into a suspend function

Google's scanner answers through callbacks. Our view model wants to read from top to bottom. `suspendCancellableCoroutine` is the bridge:

```kotlin
override suspend fun scan(): ScanResult = suspendCancellableCoroutine { continuation ->
    scanner.startScan()
        .addOnSuccessListener { continuation.resume(ScanResult.Found(it.rawValue.orEmpty())) }
        .addOnCanceledListener { continuation.resume(ScanResult.Closed) }
        .addOnFailureListener { continuation.resume(ScanResult.Unavailable) }
}
```

In Dart you would use a `Completer` and return its `future`.

The other direction is in `ShowCodeViewModel`: the network code waits in `askUser` until a button completes a `CompletableDeferred`. That is also a `Completer`.

## Leaving the screen closes the door

`ShowCodeViewModel` belongs to its screen. When you go back, the view model is cleared, its scope is cancelled, the flow stops, and `TlsPairingHost` closes the port. No code says "close the port when the user leaves". Structured concurrency does it.

`SendViewModel` is the opposite. It is created above the screens, because a transfer must continue while you look at Settings.

**Choose where a view model lives by asking when its work must stop.**

## New terms

| Term | Meaning |
|---|---|
| **Typed route** | A screen address that is a class: `ShowCodeRoute(receivingPort)`. The compiler checks the arguments. |
| **Quiet zone** | The empty border around a QR code. Without it scanners do not find the code. |
| **Google Play services** | Google's own app on most Android phones. It opens the camera for us. |
| **Thread dump** | A list of what every thread is doing right now. The best tool for a program that hangs. |

## If you know Flutter

| Flutter | Here |
|---|---|
| `Completer` | `suspendCancellableCoroutine`, `CompletableDeferred` |
| `GoRouter` with typed routes | `composable<ShowCodeRoute> { it.toRoute<ShowCodeRoute>() }` |
| `mobile_scanner` plugin | `CodeScanner` with one Android class |
| `ChangeNotifierProvider` above or below the route | `koinViewModel()` above or inside `composable` |

## Android and desktop

| | Android | Desktop |
|---|---|---|
| Role | Scans | Shows the code |
| Own name | The name from Settings, or the model | The computer's name from the system |
| Permission | Local network, asked before scanning. No camera permission. | None |

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| `SendViewModel` apart from `ConnectViewModel` | One view model for both | A paired laptop needs no connecting step. Typing an address will be easy to remove in Phase 5. |
| Google's scanner | Our own camera screen | No camera permission, and less code. It needs Play services. |
| Question on the pairing screen | A dialog | The code disappears, and the question takes its place |
| Always black on white | Theme colours | Many scanners cannot read an inverted code |
| New code only after a button press | A new code by itself | A forgotten screen would keep the port open forever |
| Network permission and back button in `core/designsystem` | A copy in each feature | Two features need them now, and features may not depend on each other |

## A bug worth remembering

The first real pairing got stuck on "Saving…". All tests were green.

1. **Where?** The database already contained the phone, so the hang came after saving and before answering.
2. **What runs there?** `ownDevice()`, which asked for the laptop's name with `InetAddress.getLocalHost()`.
3. **Proof:** the Mac's log showed a network lookup starting right after I pressed Pair, with no answer before I closed the app. In a small test program, a lookup of an unknown `.local` name took 5 seconds.
4. **Why was the second try fast?** macOS had saved the answer. That makes such bugs hard to find.

The fix reads the name from the system and not from the network. **A harmless-looking getter can do network work. Read its documentation.**

## Test results

Run by Claude on 24 December 2026, with the Android 17 emulator and a Mac.

| Check | Result |
|---|---|
| Pair with the real apps | The emulator's camera scanned the real code from the laptop's window. Both sides saved each other. |
| Restart both apps, tap the laptop, send | Worked without pairing again. The file was identical. |
| Press "Do not pair" | Both sides say so, and nothing is saved |
| Wait 2 minutes | "The code expired", and the port is closed |
| Go back while the code is shown | The port closes |
| Scan an old code | "The laptop did not answer" |
| Laptop app closed, then it forgets the phone | The right message each time. "Try again" sends the same files. |
| Refuse the network permission | Explained on the screen |
| Android stops the app on the Send screen | Opens on Devices, no crash |
| Connect by address | Still works (replaced by the matching code in Phase 5) |
| Dark theme and double text size on the phone | Readable |
| Tests, builds, lint, iPhone build and start | Passed |
| Protections removed on purpose, in a copy | 14 of 14 noticed |

A test also found a mistake before the app did: an old "No answer" message stayed on the screen after pairing again.

**Not tested:** a real phone, a phone without Play services, Windows and Linux.

**Honest limits**
- Google's scanner reports usage statistics to Google. The log of the real app shows these reports being prepared. We give it no files and no device list, but it does read the pairing code.
- When the laptop gets a new address, the phone cannot find it until you pair again. Phase 6 solves this.
- A paired device cannot be removed yet. Phase 5 adds that.

## Interview questions

**1. How do you wrap a callback API in coroutines?**
With `suspendCancellableCoroutine`, and `resume` in each callback. Every path must resume exactly once, or the caller waits forever.

**2. How do features work together without depending on each other?**
Each reports events through lambdas. The app module knows all features, and connects one's event to another's screen.

**3. Where should a view model live?**
In the smallest scope in which its work must continue. Pairing stops with its screen. A transfer must not.

**4. An app hangs only the first time. How do you find out why?**
Narrow it down with evidence: what was already saved, a thread dump, the system log. Suspect caches when the second try is fast.

**5. What happens to a view model when Android stops the app in the background?**
It is lost. Android can later restore the last screen, but the view model is new and empty. `SendScreen` notices that no laptop is chosen, and goes back.

## Your exercise

Show the user how much time the QR code has left.

1. The lifetime is known only in `TlsPairingHost`. Add it to `PairingEvent.Ready`.
2. Count down in `ShowCodeViewModel`, not in the composable. Test it with virtual time (`advanceTimeBy`).
3. Should a screen reader announce every second? What would be better?
