# Phase 6: Automatic discovery

| Step | Status |
|---|---|
| 1. The laptop announces itself | Built, waiting for review |
| 2. The phone finds paired laptops | Built, waiting for review |
| 3. Pair without typing an address | Built, waiting for review |

# Step 1: The laptop announces itself

**What it does:** while the laptop can receive files, it tells the network "a Free Setu receiver is here, on port 48620". The phone does not listen yet, so nothing changes on screen, with one exception: the message "This computer is not connected to a network" now comes and goes by itself.

## Read the code in this order

1. `core/network/.../discovery/ServiceAnnouncer.kt`: what we need, without a library
2. `core/network/.../discovery/ReceiverAnnouncement.kt`: what we say, and what we do not say
3. `core/network/.../tls/TlsPeerListener.kt`: `followNetwork`. **The most important function of this step.**
4. `core/network/.../tls/LocalAddresses.kt`: how we notice a new Wi-Fi
5. `core/network/src/jvmMain/.../discovery/JmDnsAnnouncer.kt`: the only file that knows JmDNS

## How devices find each other: mDNS

On the internet, a DNS server knows which name has which address. At home there is no such server. With **mDNS** (multicast DNS) every device answers for itself:

```
phone:   "Who offers _freesetu._tcp?"      to everyone, at 224.0.0.251
laptop:  "I do. freesetu-6f078130, port 48620, address 192.168.31.118"
```

Printers and Chromecast work the same way. Apple calls it Bonjour.

**Everyone can hear this, and everyone can lie.** So it only says **where** a device may be. The saved key still proves **who** it is, during the TLS connection.

## What we say, and what we do not say

```
type:  _freesetu._tcp
name:  freesetu-6f078130              random
port:  48620
v:     1                              version of this format
salt:  6f078130a1b2c3d4               random
id:    hash(purpose, salt, key)       the first 8 bytes
```

The phone must recognize **its** laptop. The easy way is to send the key fingerprint. But then a café, an airport and an office could all see that the same laptop was there.

With a salt, the id is different every time. A paired phone knows the key, calculates the same hash, and compares. Everybody else sees random characters.

**Honest limit:** somebody who connects to the laptop can still see its key during the TLS handshake. The salt stops people who only listen.

JmDNS also announces the name of the computer, unless you give it another one. That is often "Manishs-MacBook". A test makes sure that we do not.

## One line that follows the Wi-Fi

```kotlin
watchAddresses().collectLatest { addresses ->
    send(NetworkChanged(isOnNetwork = addresses.isNotEmpty()))
    if (addresses.isNotEmpty()) announcer.announce(...)     // runs until it is cancelled
}
```

`announce` never returns by itself. When new addresses arrive, `collectLatest` cancels the running block, **waits until it has cleaned up**, and starts again. So the old announcement is always taken back before the new one starts. With `collect`, the second address would never be handled.

## Saying goodbye

An announcement stays valid for up to an hour. Without a goodbye, phones would show a laptop that is switched off.

Cancelling the coroutine sends the goodbye. But when the user quits the app, Java stops, and does not wait for coroutines. A **shutdown hook** is a thread that Java starts before it stops:

```kotlin
val goodbye = lazy { dns.close() }
```

Now two places can call it: the coroutine and the hook. `lazy` runs the block only once, and the second caller **waits** for the first. Exactly what we need, in one word.

## A bug that only the real app showed

macOS blocked the app at first. After the permission was given, the running app still did not announce itself. The code looked right:

```kotlin
try { announceOn(...) } catch (_: IOException) { delay(retryDelay) }   // then try again
```

But no exception ever came. When JmDNS cannot send, it stops itself and writes that only to its own log. Our code waited forever for something that was already dead. **Every new Mac user would have met this**, because the app starts before the user presses Allow.

Now `waitUntilItStops` looks every 10 seconds whether JmDNS is still announcing. If not, it starts again. The test uses a JmDNS whose `send` always fails, like on the blocked Mac.

**The lesson:** `catch` handles only the failures that somebody tells you about. For work that runs for a long time, also check that it is still alive.

## New terms

| Term | Meaning |
|---|---|
| **Multicast** | One message for every device that wants to listen |
| **mDNS / DNS-SD** | Names without a server / finding services with it |
| **TXT record** | Small key and value pairs in the announcement |
| **Salt** | A random value in a hash, so the same input gives another result |
| **Shutdown hook** | Code that Java runs before it stops |
| **Polling** | Looking again and again, because nobody tells you about a change |

## If you know Flutter

| Flutter | Here |
|---|---|
| `nsd` or `bonsoir` package | `ServiceAnnouncer` with JmDNS on desktop |
| `switchMap` from RxDart | `collectLatest` and `flatMapLatest` |
| `stream.distinct()` | `distinctUntilChanged()` |
| `late final x = ...` | `by lazy` and `lazy { }` |

## Android and desktop

Only the laptop announces, because only the laptop receives. Android gets its own `ServiceAnnouncer` with `NsdManager` in Phase 7, when phones can receive. `TlsPeerListener` will not change. That is what the interface is for.

Android has a callback for network changes. Java has none, so the desktop looks every 5 seconds.

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| Announcing belongs to `TlsPeerListener` | A separate part of the app | Port open and announcement always start and end together |
| A blocked network is not an error | Showing "Failed" | QR code and typed address still work |
| Look every 10 seconds, and start again if needed | Trust that JmDNS reports problems | It does not. The user may also allow the permission later. |
| Use `isAnnounced` from the inner part of JmDNS | Only its public part | The public part cannot tell whether it still works. An update of JmDNS could change this, and then the build or the test fails. |
| A random name | The name of the laptop | Everyone on the Wi-Fi can read it |

## A test that failed sometimes

The test that uses the real network passed alone, and failed when the computer was busy: a found service had no properties. More waiting would have hidden that. A small program that printed every event showed the reason. JmDNS reports a service **as soon as the first part arrives**, and the properties follow a few milliseconds later. This happened every time, not only sometimes.

The announcement was right, and the test was wrong. But the phone in step 2 must handle the same thing.

## Test results

Run by Claude on 24 December 2026.

| Check | Result |
|---|---|
| Another program finds the service with all values | Passed, 8 of 8 times on a busy computer |
| The Mac app before the permission was given | Not announced. Receiving still ran. |
| The Mac app with the permission, started normally | Apple's `dns-sd` found it about 8 seconds after opening |
| What the announcement says | Random name, port, version, salt, id and address. No name of a person or computer, and no key. |
| The app quits | The entry was gone after about 2 seconds |
| All tests, builds, lint and the iPhone build | Passed |
| 10 rules broken on purpose, in a copy | All 10 noticed |

**Not tested:** pressing Allow while the fixed app is running (only with a simulated block), changing the Wi-Fi with the real app (only with a simulated change), Windows, and a real phone.

**macOS needs a permission.** Since macOS 15, an app may use multicast only if the user allows it: System Settings → Privacy & Security → Local Network. Programs started from a terminal were not blocked. **So always test the packaged app, and start it like a user does.** Otherwise everything looks fine until a user has it.

JmDNS writes "No SLF4J providers were found" to the terminal. It is harmless: it only means that JmDNS has no place to write its log.

## Interview questions

**1. How do devices find each other without a server?**
With mDNS. A device sends a question to a multicast address, and the device that offers the service answers.

**2. Can you trust what discovery finds?**
No. Anyone can announce anything. It gives an address to try, and the TLS key decides who it is.

**3. What is the difference between `collect` and `collectLatest`?**
`collect` finishes one value before it takes the next. `collectLatest` cancels the work for the old value when a new one arrives.

**4. Why add a salt to a hash?**
Without it, the same input always gives the same hash. Then the hash itself is a name by which you can be followed.

**5. A test fails only sometimes. What do you do?**
Find out what happens, for example by writing down every event. A longer wait or a second try only hides the problem.

## Your exercise

The laptop looks for a new address every 5 seconds, even when nothing changes.

1. Write a test for `watchLocalAddresses` with virtual time. What must you pass in to make it testable?
2. How would you prove that it emits only when the addresses really change?

# Step 2: The phone finds paired laptops

**What it does:** the Devices screen says "Nearby. Tap to send files." when a paired laptop is on the same network. Files then go to the address it has **now**, not to the one it had while pairing.

## Read the code in this order

1. `core/domain/.../DeviceDiscovery.kt`: what a screen may ask, and the two possible answers
2. `core/network/.../discovery/FindReceivers.kt`: from "somebody announces something" to "this is my laptop, probably"
3. `core/network/src/androidMain/.../discovery/NsdServices.kt`: Android's callbacks become a flow. **The most important file of this step.**
4. `core/network/src/androidMain/.../discovery/NsdDeviceDiscovery.kt`: permission, search, try again
5. `feature/devices/.../DevicesViewModel.kt`: `state` and `search`
6. `core/network/.../transfer/TlsFileSender.kt`: `sendToFirstMatch`

## From callbacks to a flow

Android's `NsdManager` calls your object when something happens. The rest of our app uses flows. `callbackFlow` is the bridge:

```kotlin
callbackFlow {
    val listener = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(service: NsdServiceInfo) { trySend(Change.Added(...)) }
        ...
    }
    nsd.discoverServices(type, PROTOCOL_DNS_SD, listener)
    awaitClose { nsd.stopServiceDiscovery(listener) }
}
```

- `trySend` works from a normal function, because a callback cannot suspend.
- `awaitClose` keeps the flow open, and runs its block when nobody collects any more. Forgetting it is an error, so you cannot forget to stop the search.

First Android tells only the **name** of a service. A second question gives the address and the properties:

| Android | How |
|---|---|
| 14 and later | `registerServiceInfoCallback`: stays open and reports every change |
| 10 to 13 | `resolveService`: one answer, and only one question at a time. A `Mutex` makes the others wait. |

## Search only while somebody looks

Searching keeps the Wi-Fi of the phone awake. So it runs only while the Devices screen is open:

```kotlin
val state = combine(list, search(), ...) { ... }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), Loading)
```

`WhileSubscribed` starts the flows above it when the first screen collects `state`, and stops them 5 seconds after the last one has gone. Turning the phone closes and opens the screen in less than a second, so the search simply goes on.

`flatMapLatest` starts a new search when the list of paired devices changes, and stops the old one.

## An address is only a guess

Anyone on the network can copy the announcement of your laptop, and put their own address in it. If we believed the first answer, an attacker could stop you from sending. They could never **receive** your files, because they do not have the laptop's key.

So we keep up to 3 addresses for each laptop, and add the saved one at the end. `sendToFirstMatch` tries them in order. Only the device with the right key gets a connection.

Other rules for hostile announcements:
- Only addresses of a local network count. Otherwise somebody could make your phone connect to a server on the internet.
- The salt must be exactly 16 characters.
- At most 50 services are looked up.

## The permission

Android 17 asks the user before an app may use the local network. We ask only after a tap. Without the permission, the Devices screen shows a button "Find my laptops on this Wi-Fi", and the laptop can still be tapped, with its saved address.

## New terms

| Term | Meaning |
|---|---|
| **NSD** | Network Service Discovery: Android's name for mDNS and DNS-SD |
| **`callbackFlow`** | Turns an API with callbacks into a flow |
| **`awaitClose`** | Cleans up when the flow ends |
| **`WhileSubscribed`** | Runs a shared flow only while somebody collects it |
| **`Mutex`** | A lock that suspends instead of blocking the thread |
| **NAT** | A router that hides a network behind one address. The emulator has one. |

## If you know Flutter

| Flutter | Here |
|---|---|
| `EventChannel` from native code | `callbackFlow` |
| `StreamController(onListen:, onCancel:)` | `callbackFlow` with `awaitClose` |
| `autoDispose` with `keepAlive` in Riverpod | `WhileSubscribed(5.seconds)` |
| `switchMap` in RxDart | `flatMapLatest` |

## Android and desktop

Only phones search for now, because only phones send. The desktop gives the screen a `DeviceDiscovery` that finds nothing. In Phase 7 it gets a real one, and the screen does not change.

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| Try several addresses | Believe the first announcement | A copy cannot stop you from sending |
| Keep the saved address as the last try | Only use what was found | Some networks block searching |
| Say "Nearby", but never "not nearby" | A green or grey dot | A blocked search does not mean that the laptop is off |
| Search while the screen is open | Search all the time | Battery |
| Android's own search | JmDNS on Android too | Android's needs no library, and handles Wi-Fi changes |

## Bugs that testing found

**1. Back from the settings too quickly.** The search looked at the permission once, and then ended. A user who allowed it and came back within 5 seconds still had the old search. Now it looks again every second until it is allowed.

**2. The laptop said "failed" after its own user said "different".** This was in Phase 5, and happened in about 3 of 1,000 tries. The laptop sends its no, the phone hangs up at once, and sometimes the hang-up was noticed first. Nothing was ever paired by mistake. Now a hang-up after a no does not count.

**3. A test that talked to Android Studio.** A pairing test failed about 2 times in 1,000. A server on port 0 gets "any free port", but macOS may choose one that another program already uses on 127.0.0.1. Then that program answers. The tests now ask for a port that is free there. The app itself never had this problem, because phones use the Wi-Fi address.

A test that fails sometimes has a reason. Two of these three were found because a rare failure was not simply run again.

## Test results

Run by Claude on 24 December 2026.

| Check | Result |
|---|---|
| Android 17 emulator finds the real Mac app | Yes, after the permission was given |
| The Mac app restarts with a new name and id | Recognized after opening the screen again. Step 3 explains why the emulator needs that. |
| Send a 3 MB file to the found address, with the saved one switched off, on Android 10 and 17 | Same SHA-256 on the Mac |
| Permission: refuse, refuse again, allow in the settings | Text and button are right. The search starts after coming back. |
| Dark theme with double text size | Nothing is cut off |
| All tests on the Mac, Android 10 and Android 17, all builds, the iPhone build | Passed |
| 15 rules broken on purpose, in a copy | All 15 noticed |

On Android 10, the emulator does not hear the Mac. There a helper on the emulator repeated the Mac's real announcement, and passed the connection on to the Mac.

**Not tested:** real phones, a real change of Wi-Fi, Android 11 to 16, and Windows.

**Known limit:** when the laptop is closed or loses its power, it cannot say goodbye. Then "Nearby" can stay until you open the screen again. Sending shows "No answer" in that case.

## Interview questions

**1. How do you turn a callback API into a flow?**
With `callbackFlow`. The callback uses `trySend`, and `awaitClose` removes the callback when nobody collects any more.

**2. What does `WhileSubscribed(5_000)` do, and why 5 seconds?**
It stops the work above it 5 seconds after the last collector has gone. The pause is longer than a rotation, so the work does not start again, and short enough to save battery when the user leaves.

**3. What is the difference between `Mutex` and `synchronized`?**
A `Mutex` suspends the coroutine, so the thread can do other work. `synchronized` blocks the thread, and must not contain a suspending call.

**4. An attacker announces your laptop with a wrong address. What happens?**
The phone tries it, sees the wrong key, sends nothing, and tries the next address.

**5. Why is a found address not saved as the new one?**
It is not needed: the search finds the current one each time. And what comes from the network should not change saved data without a check.

## Your exercise

After a file was sent to a found address, that address is proven to be right. Save it, so sending also works on a network that blocks searching.

1. Which class knows both the address that worked and that the key was right?
2. What must `SendEvent` or `SendOutcome` tell the view model?
3. Write the test first: "after sending to a new address, the paired device has that address".

# Step 3: Pair without typing an address

**What it does:** a phone that cannot scan shows a list of the laptops that wait for it. The user taps one, compares 6 digits, and is done. Typing the address is still possible.

## Read the code in this order

1. `core/domain/.../PairingDiscovery.kt`: what the screen may ask
2. `core/network/.../discovery/PairingAnnouncement.kt`: what the laptop says, and how the phone reads it
3. `core/network/.../pairing/TlsMatchingHost.kt`: `waitForGuest`. When the announcement starts and stops. **The most important part of this step.**
4. `core/network/src/androidMain/.../discovery/NsdSearch.kt`: the part that both searches share
5. `feature/pairing/.../match/ChooseLaptopViewModel.kt`: `state` and `pairWith`. It was called `EnterAddressViewModel` in Phase 5.
6. `feature/pairing/.../match/LaptopList.kt`: the list, the permission, and "Looking for laptops…"

## The way through the app

```
Laptop:  Pair a phone ─> QR code ── "Can't scan?" ─> waits, and tells its name ─> 106067 ─> Paired
Phone:   Pair with a laptop ─────── "Can't scan?" ─> list ─> tap the laptop ────> 106067 ─> Paired
```

## A name, but only for a short time

In step 1, the laptop hid its name, because a name such as "Manish's MacBook" tells everyone in a café who is there. But in a list, the user needs a name.

So there are two announcements:

| Service | When | Contains |
|---|---|---|
| `_freesetu._tcp` | Always while receiving | An id that only paired phones understand |
| `_freesetu-pair._tcp` | Only while the "Can't scan?" screen is open, for up to 2 minutes | The name of the laptop |

The announcement also stops when a phone has started. There is only one try, so for any other phone the row would be a dead end.

## Ending work at the right moment

`waitForGuest` starts the announcement in its own coroutine:

```kotlin
val ready = CompletableDeferred<List<PeerAddress>>()
val announcing = launch { announce(ready.await()) }
```

A `CompletableDeferred` is a box for one value that comes later. The coroutine waits until the port is open and the addresses are known.

At the end there is `announcing.cancel()`, and not `cancelAndJoin()`. Saying goodbye takes JmDNS some seconds. `cancel` only asks it to stop, so the user sees "Paired" at once. `cancelAndJoin` would wait. The flow itself still ends only after the goodbye, because a scope always waits for its children.

## The list proves nothing

Anyone can announce the name "Office Mac". Tapping a false one gives a connection to the attacker. Then the 6 digits are the protection: the laptop of the user shows other digits, or none at all. That is why the question says "Compare all 6 digits", and why choosing from a list does not replace it.

The name comes from the network, so `DeviceName` removes characters that could turn the text around or add lines. Addresses outside the local network are ignored.

## One search object for two searches

Android 10 to 13 can look up only one service at a time. The Devices screen still searches for 5 seconds after it closes, while the pairing screen already starts its own search. With two separate `Mutex` locks, they would disturb each other. So Koin makes one `NsdSearch`, and `NsdDeviceDiscovery` and `NsdPairingDiscovery` both use it. This is composition: neither needs a base class.

## New terms

| Term | Meaning |
|---|---|
| **`CompletableDeferred`** | A value that arrives later. Others can wait for it. |
| **`cancel` and `cancelAndJoin`** | Ask a coroutine to stop, and ask it to stop and wait until it has |
| **Goodbye packet** | An mDNS message with a lifetime of 0: "forget me" |
| **TXT record** | The small properties of an announced service. Each can have 255 bytes. |

## If you know Flutter

| Flutter | Here |
|---|---|
| `Completer` | `CompletableDeferred` |
| `StreamBuilder` with a list | `collectAsStateWithLifecycle` and `forEach` |
| `ValueKey` in a list | `key(laptop.address)` |
| One provider that two others watch | `single { NsdSearch(...) }` in Koin |

## Android and desktop

| | Laptop | Phone |
|---|---|---|
| Work | Announces with JmDNS | Searches with `NsdManager` |
| Permission | macOS asks once. The screen says where to change it. | Android 17 asks after "Can't scan?". Older versions do not ask. |
| Without permission | The typed address is the backup | The list shows why it is empty, a button to ask again, and typing |

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| A second service type | The name in the first one | The name stays hidden for the rest of the time |
| Show the address below the name | Only the name | Two laptops can have the same name |
| One `state` with list, typed address and step | Three flows | The screen can never show parts that do not fit together |
| Text help about the Mac permission | Finding out whether it is blocked | JmDNS does not say why it could not send, so we would only guess |
| Keep the QR code as the first way | The list as the first way | A QR code contains the key, so there is nothing to compare |

## Mistakes that testing found

Both were in my tests, not in the app:

- **A test without an end.** When its rule was broken on purpose, one test waited forever and did not fail. Now it always lets go in `finally`.
- **A test that proved nothing.** The rule "ignore other versions" could be removed and all tests still passed. All broken examples had the same address as the good one, so another rule hid them. Now each one is also checked alone.

## Test results

Run by Claude on 24 December 2026.

| Check | Result |
|---|---|
| Android 17 emulator, real Mac app: tap the laptop in the list, compare, pair | Paired, and "Nearby" a few seconds later |
| Send a 3 MB file after that | Same SHA-256 on the Mac |
| Android 10 | Paired, without a permission question. A helper repeated the announcement of the Mac. |
| QR screen open | The name of the laptop is not announced |
| Refuse the permission, then allow it with the button | Help is shown, then the list |
| "It is different" on the phone | Both say that they were not paired |
| Leave the laptop's screen | The Mac sends its goodbye. A late tap shows "No answer". |
| Dark theme, double text, turning the phone | Everything can be read and reached |
| 11 rules broken on purpose, in a copy | All 11 noticed, one only after the test was fixed |

**What the emulator cannot show:** it hears only answers to its own questions, and not messages to everyone. So a laptop that leaves stays in its list. This also explains the "Nearby" that stayed in step 2. On a real phone, both should disappear within a few seconds. **This is the most important thing to check below.**

**Not tested:** real phones, Windows, two laptops at the same time, and a screen reader.

## Test on your real phone (about 10 minutes)

**Prepare**
- Put the phone and the Mac on the same Wi-Fi. Not a guest network: those often stop devices from seeing each other.
- Mac: `./gradlew :app:desktopApp:runDistributable`. Allow the local network if macOS asks. A VPN can get in the way, so switch it off.
- Phone: turn on USB debugging, connect it, and run `androidApp` from Android Studio.

| # | Do this | You should see |
|---|---|---|
| 1 | Pair by scanning the QR code | "Paired" on both |
| 2 | Open Devices on the phone | "Nearby" within a few seconds |
| 3 | Send a photo and press Accept | The photo is in `Downloads/Free Setu` |
| 4 | Quit the Mac app and watch the phone | "Nearby" disappears within a few seconds |
| 5 | Open the Mac app again | "Nearby" comes back by itself |
| 6 | Turn the phone's Wi-Fi off and on | "Nearby" goes and comes back |
| 7 | Remove the device on both sides. On both, choose the way to pair and press "Can't scan?" | The Mac appears in the list |
| 8 | Leave that screen on the Mac | The Mac disappears from the list |
| 9 | Open it again, tap the Mac, and compare the digits | "Paired" on both |
| 10 | Send a large video | Note the time, and whether anything feels slow |

If something is different, write down the number, the phone model and its Android version.

## Interview questions

**1. How can users find a device without giving its name to everyone all the time?**
Two announcements. A permanent one with an id that only known devices understand, and a short one with the name, only while the user is pairing.

**2. A user picks "Office Mac" from a list. Why is that not enough to trust it?**
Anyone can announce any name. The keys are only connected to the right device by comparing the code, because the code is calculated from both keys.

**3. What is the difference between `cancel()` and `cancelAndJoin()`?**
`cancel` asks and returns at once. `cancelAndJoin` also waits until the cleanup is finished. Use the second when the next step needs the cleanup to be done.

**4. Why do both searches share one object?**
They share a limit of the system: one lookup at a time. A lock works only when everybody uses the same lock.

**5. How do you know that a test is good?**
Break the rule it protects and see whether it fails. A test that still passes proves nothing, and one that hangs is not much better.

## Your exercise

If a laptop is already paired, it still appears in the list like a new one. Show "Already paired" below its name.

1. The announcement does not contain the key. What do you know about the laptop at this moment, and can you trust it?
2. Is it better to show this before the tap, or after the connection, when the key is known?
3. Write the test for your choice first.
