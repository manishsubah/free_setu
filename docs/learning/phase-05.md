# Phase 5: Matching code and removing devices

| Step | Status |
|---|---|
| 1. Remove a paired device | Done |
| 2. Matching code rules: messages, the code and attack tests | Done |
| 3. Screens for the matching code | Done |

# Step 1: Remove a paired device

**What it does:** each paired device has a remove button. After a question, the device is forgotten. It cannot connect again, and a running transfer with it stops at once.

## Read the code in this order

1. `core/domain/.../PairedDevices.kt`: the new `remove`
2. `core/storage/.../AppDatabase.kt` and `RoomPairedDevices.kt`: one SQL line, and `change`, which `save` and `remove` share
3. `core/domain/.../PeerListener.kt`: `trustedKeys` replaces a yes/no function
4. `core/network/.../transfer/FileReceiver.kt`: ends the connection. **The most important file of this step.**
5. `feature/transfer/.../receive/ReceiveViewModel.kt`: decides who is trusted
6. `feature/transfer/.../send/SendViewModel.kt`: stops sending when its laptop is removed
7. `feature/devices/.../DevicesViewModel.kt` and `DevicesScreen.kt`: the button and the question

## The problem

Deleting a row from the database is easy. But the key is checked only **once**, when a device connects. After that, a removed phone could go on sending a 50 GB file.

This is a well-known security mistake: a right is checked at the start, and never again. The same happens on a website when a blocked user stays logged in.

## The idea: from a question to a stream

Before, the network code asked a question:

```kotlin
isTrusted: (KeyFingerprint) -> Boolean
```

A function answers only when somebody calls it. It cannot say "this has just changed". Now the network code gets the set itself, and can watch it:

```kotlin
trustedKeys: StateFlow<Set<KeyFingerprint>>
```

`first` waits for the moment in which a key is gone:

```kotlin
private suspend fun untilRemoved(peer: KeyFingerprint) {
    trustedKeys.first { peer !in it }
}
```

A `StateFlow` always has a current value. So this also works when the device was removed a moment **before** we started to watch. With an event such as "device removed", we would miss it.

## Two coroutines for one connection

```
connection ──┬── answerOffer   reads and writes files
             └── removal       waits for untilRemoved, then closes the socket
```

Whoever ends first ends the other. `coroutineScope` makes sure that neither of them is left behind.

**Why close the socket, and not cancel the coroutine?** Cancelling would also stop the code that tells the user what happened. Closing the socket looks like a lost connection. So the normal path runs: delete the partial file, report "Stopped before it finished".

While the laptop asks "Accept big5.bin?", nobody reads from the socket. So closing it is not noticed. For that moment, `merge(...).first()` takes whatever comes first: the user's answer or the removal.

## Not in the list is not the same as removed

A laptop that was paired a moment ago may not have arrived in the list yet. If `SendViewModel` only checked "is it in the list?", it could stop its transfer. So it compares the old list with the new one, and reacts only to a key that **was** there.

## New terms

| Term | Meaning |
|---|---|
| **Revocation** | Taking a right away again |
| **Time of check to time of use** (TOCTOU) | A mistake in which something changes between the check and the use |
| **`merge(a, b).first()`** | Takes the first answer from two sources, and cancels the other |

## If you know Flutter

| Flutter | Here |
|---|---|
| `ValueNotifier` or a `BehaviorSubject` | `StateFlow` |
| `stream.firstWhere(...)` | `flow.first { ... }` |
| `Future.any([a, b])`, but `b` keeps running | `merge(a, b).first()`, and `b` is cancelled |
| `showDialog(...)` returns a value | The question is part of `UiState`, so it survives a rotation |

## Android and desktop

The code is the same. Only the roles differ: the laptop closes the connection it receives on, and the phone stops the transfer it sends.

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| `StateFlow` of keys | `isTrusted` plus a second "removed" callback | One source of truth. The check and the change can never disagree. |
| Forget the device only on this side | Tell the other device | It may be switched off, or lost. The removal must work without it. |
| Remove takes back "Allow" too | Forget only the pairing | "Removed" must mean removed, however the trust began |
| `SendViewModel` watches the list | `DevicesScreen` tells it | It works for every way to remove a device, now and later |
| Ask before removing | Undo afterwards | To undo, you would have to pair again |

## Test results

Run by Claude on 24 December 2026, with the Android 17 emulator and a Mac.

| Check | Result |
|---|---|
| Remove the phone on the laptop while it sends 3 GB | Stopped at once. No partial file and no open connection. |
| The removed phone tries again, after a restart of the laptop app | "The laptop does not recognize this phone. Pair again." |
| Remove the laptop on the phone during a transfer | Stopped at once. The laptop shows "Cancelled on the phone". |
| All network tests | 76 passed on the Mac, 66 on the emulator |
| Storage tests | 17 passed |
| All other tests, builds, lint and the iPhone build | Passed |
| Protections removed on purpose, in a copy | 11 of 12 noticed. The last one was a line that did nothing, so it was deleted. |

One new test was wrong at first. It passed before the feature existed, because it took its own time limit for a closed connection. **Always watch a new test fail once.**

**Not tested:** real phones, Windows and Linux.

**Honest limits**
- The other device keeps showing this one in its own list until it is removed there as well.
- A removed phone that tries again still makes the laptop ask about its key. Step 3 deletes that question.

## Interview questions

**1. You block a user, but they are still connected. What went wrong?**
The right was checked only at login. Long connections must also react when the right is taken away.

**2. Why `StateFlow` and not `SharedFlow` for the trusted keys?**
It always has a current value. A new watcher sees the truth at once, and cannot miss a change that came just before.

**3. How do you wait for whichever of two things happens first?**
`merge(a, b).first()` or `select`. Both cancel or drop the loser, so no work is left behind.

**4. Why does cancelling a coroutine not stop a blocked socket read?**
Cancellation is cooperative: code must reach a suspension point. A thread that waits in `read` does not. Closing the socket ends the read.

**5. Why is the open question part of the `UiState`?**
It survives rotation, it can be tested without a screen, and it disappears by itself when the device leaves the list.

## Your exercise

Show how many devices are paired in the title: "Devices (2)".

1. Where should the number be calculated: in the view model, the state or the composable?
2. Use a plural or a format string from Compose resources, not text in code.
3. What should the title show while the list is loading?

# Step 2: Matching code rules

**What it does:** two devices can now pair without a camera. Both calculate the same 6 digits, and both users confirm. There are no screens yet, so the apps look the same as before. Step 3 adds them.

## Read the code in this order

1. `core/domain/.../Matching.kt`: the two roles, and the question for the user
2. `core/protocol/.../MatchingMessage.kt`: the four new messages
3. `core/network/.../pairing/MatchingMath.kt`: how the 6 digits are calculated
4. `core/network/.../pairing/TlsMatchingHost.kt`: the laptop. **The most important file of this step.**
5. `core/network/.../pairing/TlsMatchingGuest.kt`: the phone
6. `core/network/.../pairing/PairingServer.kt` and `PairingResult.kt`: what both ways to pair share
7. `core/network/src/jvmCommonTest/.../pairing/MatchingTest.kt`: the attacks. Start with `anAttackerInTheMiddleCausesDifferentCodes`.

## The problem: an attacker in the middle

```
phone  <── encrypted ──>  attacker  <── encrypted ──>  laptop
```

Both connections use TLS and look perfect. The phone believes that it talks to the laptop. Without a camera there is no safe channel for the laptop's key, so the devices cannot notice this alone. The **user** must compare something.

The attacker has its own key. So the phone and the laptop see different keys, and a code made from the keys is different too.

## Why not simply hash the keys?

Six digits have only 1,000,000 values. An attacker can create keys until the codes match by chance. A laptop does that in minutes.

So each device adds a random number. But then the **order** matters. Whoever sees the other number first could choose their own until the code fits.

## The sealed envelope

```
 phone                                        laptop
 picks number A
 hash of A and both keys    ── MatchOffer ─>
                            <─ MatchNumber ─   picks number B
 A                          ── MatchReveal ─>  checks A against the hash
 code from keys, A and B                       code from keys, A and B
 user: "It matches"         ── MatchConfirmed ─>
                                               user: "It matches"
                                               saves the phone
 saves the laptop           <─ PairAccepted ─
```

The hash is like a sealed envelope on the table. The laptop cannot read A yet, and the phone can no longer change it. This is called a **commitment**.

## One try only

The commitment alone is not enough. An attacker could start with the laptop, look at the code, leave, and start again. After about a million tries the code fits, and only then does the attacker continue.

So the first device that sends `MatchOffer` uses up the attempt, even if it leaves. The user must open the screen again. That leaves the attacker one chance in a million, each time a user starts.

**The price:** somebody on the Wi-Fi can disturb a pairing by using up the attempt. For a security feature, failing is better than being tricked.

## The phone never accepts every key

It does not know the laptop's key before the first connection. The simple way is a trust manager that accepts everything, and those tend to be reused in the wrong place. Instead the phone connects twice: once with "trust nobody", which only reveals the key, and once with exactly that key.

## Waiting for two people

```kotlin
merge(
    flow { emit(userOfTheLaptopAgrees()) },
    flow { emit(guestAgrees(connection)) },
).all { it }
```

`all` stops at the first `false`, and `merge` cancels the other question. So a "no" on one device closes the question on the other one.

## New terms

| Term | Meaning |
|---|---|
| **Commitment** | A hash that binds you to a value before you show it |
| **Short authentication string** | A few digits that people compare, instead of a long key |
| **Numeric comparison** | The name for this in Bluetooth, which uses the same idea |
| **Domain separation** | Adding a purpose such as `commitment` or `code` to a hash, so a result for one use is useless for another |

## If you know Flutter

| Flutter | Here |
|---|---|
| `sha256.convert(...)` from `crypto` | `MessageDigest` from Java |
| `Random.secure()` | `SecureRandom` |
| `stream.every((x) => x)` | `flow.all { it }` |
| `sealed class` with `switch` | `sealed interface` with `when`. Adding the new messages made the compiler point to code that had to handle them. |

## Android and desktop

The code is the same and lives in `jvmCommonMain`. An iPhone version needs only SHA-256 and random numbers, which iOS has.

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| `MatchingHost` apart from `PairingHost` | One host that accepts both | With a QR code, only a device that knows the secret can ask the user something. If the same port accepted matching codes, a stranger could avoid that rule. |
| Fixed port 48621, or a free one if it is busy | Always a free port | The user types only the address |
| `PairingServer` as a helper object | A base class for both hosts | Composition. Each host shows only what is special about it. |
| Both users confirm | Only the laptop | Each device protects its own list |
| Save first on the laptop | At the same time | The phone never believes in a pairing that the laptop does not have |

## Test results

Run by Claude on 24 December 2026.

| Check | Result |
|---|---|
| Matching over real TLS | 19 tests passed on the Mac and on the Android 17 emulator. 3 repeats were stable. |
| All network tests | 98 passed on the Mac, 88 on the emulator |
| All other tests, builds, lint and the iPhone build | Passed |
| Protections removed on purpose, in a copy | 12 of 12 noticed in the end |

Two tests came from this last check. One removed protection was not noticed: a phone that starts just before the time is over must be able to finish. Another was noticed only by the calculation test, so there is now an attacker who forwards every message unchanged.

**Not tested:** the two real apps, because nothing in them uses this yet. That is step 3. Windows was not tried.

**Honest limits**
- The code protects only if people really compare it. Somebody who always presses "It matches" is not protected.
- A device on the same Wi-Fi can use up the attempt, or make a question appear while the screen is open. It cannot pair without a yes from the user.

## Interview questions

**1. Both connections are encrypted. How can there still be an attacker?**
Encryption hides data from others. It does not say who is at the other end. That needs authentication.

**2. Why is a hash of both keys, shortened to 6 digits, not safe?**
There are only a million results, so an attacker can create keys until they match.

**3. What does a commitment do?**
It fixes a value before the other side shows its own. Nobody can choose a number that fits.

**4. Why may a device not simply try again after a mistake?**
Each try is a chance of one in a million. Unlimited tries turn that into certainty.

**5. Why is `SecureRandom` needed, and not `Random`?**
`Random` can be predicted from a few of its results. An attacker who can guess the number does not need to break the hash.

## Your exercise

Show the code as `482 913`, because groups are easier to compare.

1. Where does the space belong: in `MatchingCode`, in the state or in the composable?
2. Write a test first. What about `000123`?
3. Step 3 already makes a screen reader say each digit. Does that still work with your space?

# Step 3: Screens for the matching code

**What it does:** a phone without a working scanner can pair now. The laptop shows its address, the user types it on the phone, and both devices show the same 6 digits. This replaces "Connect by address" and the comparison of long keys from Phase 1.

## Read the code in this order

1. `feature/pairing/.../match/ShowAddressViewModel.kt`: the laptop's states. Start with the sealed interface.
2. `feature/pairing/.../match/EnterAddressViewModel.kt` (since Phase 6 `ChooseLaptopViewModel.kt`): the same for the phone, plus the typed address
3. `feature/pairing/.../UserAnswer.kt`: how a coroutine waits for a button. **The most useful idea of this step.**
4. `feature/pairing/.../match/CodeQuestion.kt`: one question, used by both screens
5. `app/shared/.../navigation/AppNavigation.kt`: `replace` closes one way to pair before it opens the other
6. `feature/transfer/.../receive/ReceiveViewModel.kt`: now shorter, because only paired phones can connect

## The way through the app

```
Laptop:  Pair a phone ─> QR code ── "Can't scan?" ──────────> address ─> 372374 ─> Paired
Phone:   Pair with a laptop ── "Can't scan? Type an address" ─> address ─> 372374 ─> Paired
```

## Waiting for a button

The network code calls a function and wants `true` or `false`. But a person answers seconds later, by pressing a button. `CompletableDeferred` connects the two:

```kotlin
suspend fun await(showQuestion: () -> Unit): Boolean {
    val answer = CompletableDeferred<Boolean>()
    current.value = answer
    showQuestion()
    return answer.await()        // waits here, without blocking a thread
}

fun give(isYes: Boolean) { current.value?.complete(isYes) }
```

In Flutter this is a `Completer<bool>`: `completer.future` and `completer.complete(true)`.

Each question gets a **new** `CompletableDeferred`. With one that is reused, a "yes" for the first phone would also count for the next one.

## The late answer

The user of the phone presses "It is different" while the user of the laptop is about to press "It matches". The laptop already shows the result when the press arrives. So the press may change the screen only if the question is still there:

```kotlin
_state.update { if (it is ShowAddressUiState.Comparing) ShowAddressUiState.WaitingForAnswer else it }
```

## One way to pair at a time

"Can't scan?" does not open a second screen on top of the QR code. It **replaces** it. The view model of the QR screen is cleared, its coroutine is cancelled, and its port closes. On the Mac, `lsof` showed exactly that: the QR port was gone when 48621 was open.

This is **structured concurrency** at work. Nobody wrote "close the port when the user leaves". The port belongs to a flow, the flow to `viewModelScope`, and the scope to the screen.

## What was removed, and why that is good

| Removed | Why |
|---|---|
| `ConnectScreen`, `ConnectViewModel` | The matching code does the same job, and is easier and safer |
| The question "A phone wants to connect. Is this the key…?" | Any device on the Wi-Fi could make it appear. Strangers are now refused without a question. |
| `ListenerEvent.Refused` and `Connected` | Nobody used them any more |
| The interface `PeerConnector` | Only one class implemented it, and no feature needed it any more. An interface without a reason is only more code. |

Now there is **one rule**: a device can connect only if it is paired. One rule is easier to test than one rule with an exception.

This also made a trick possible. `stateIn(scope)` without a start value suspends until the first list has arrived. So "do not listen before the list is known" needs no extra variable.

## New terms

| Term | Meaning |
|---|---|
| **`CompletableDeferred`** | A result that somebody else fills in later. Dart calls it `Completer`. |
| **`stateIn`** | Turns a flow into a `StateFlow`, which always has a current value |
| **Attack surface** | Everything a stranger can reach. Less code there means fewer mistakes there. |

## Android and desktop

The desktop app shows the address, and the phone app types it. Both screens are in `commonMain`. Only the modules in `Dependencies.jvm.kt` and `Dependencies.android.kt` decide which one an app gets.

The usual port is not shown. If another app uses 48621, the laptop picks a free port and shows it, such as `192.168.1.5:50000`.

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| "Can't scan?" on the QR screen | A second button on the Devices screen | One way to start. The QR code stays the first choice. |
| The question on the pairing screen | A dialog on top of everything | It can appear only when the user has opened this screen |
| `UserAnswer` as a small class | A base class for the view models | Composition. Three view models use it. |
| The digits are read one by one | The normal text | A screen reader would say "three hundred seventy-two thousand…" |

## Test results

Run by Claude on 24 December 2026, with the Mac app and the Android 17 emulator.

| Check | Result |
|---|---|
| Pair by address and code | Works. Both showed `372374`, and `972058` the second time. |
| "It is different" on the Mac | The question on the phone closed by itself. Nobody was paired. |
| Connect while the Mac is not waiting | "No answer", and the address stays in the field |
| Rotate, dark theme and double text size during the question | The question stays, and everything is readable |
| Send a file after pairing | Arrived, with the same checksum |
| Send after the Mac removed the phone | Refused. The Mac asks nothing. |
| Pair by QR code | Still works |
| All tests, builds, lint and the iPhone build | Passed |
| 11 rules broken on purpose, in a copy | All 11 noticed |

**Not tested:** real phones, Windows, and a screen reader. The emulator did not use the address on the screen. It reaches the Mac at `10.0.2.2`.

## Interview questions

**1. How does a coroutine wait for a button press?**
It suspends on a `CompletableDeferred`. The click completes it. No thread is blocked while the user thinks.

**2. When would you delete an interface?**
When it has one implementation and no test, platform or module needs another one.

**3. What happens to `viewModelScope` when the screen is gone?**
It is cancelled, and with it every coroutine inside. Here that also closes the network port.

**4. Why is a sealed interface better for a screen than several booleans?**
Booleans allow nonsense, such as "loading" and "failed" together. A sealed type is always exactly one state, and `when` must handle all of them.

**5. Why is asking the user not always safer?**
People get used to pressing "Allow". Ask only when the user has started something and can really judge the answer.

## Your exercise

The laptop does not show how much time is left. Add a line such as "1:43 left".

1. Where should the time come from: the view model or the composable?
2. How can a test check it without waiting for 2 minutes? Look for `runTest` and `advanceTimeBy`.
3. What should a screen reader do? A text that changes every second must not be read every second.
