# Phase 3: Real protocol

| Step | Status |
|---|---|
| 1. Messages: types, encoding and limits | Built, waiting for review |
| 2. Rules: a state machine, connected to the network | Built, waiting for review |
| 3. Screens: several files, total progress, a result per file | Built, waiting for review |

# Step 1: Messages

**What it does:** defines everything two devices can say to each other, turns it into bytes, and refuses anything that is not correct. The app uses it from step 2 on.

## Read the code in this order

All paths are inside `core/protocol/src/`.

1. `commonMain/.../Message.kt`: **start here.** The whole conversation is drawn at the top.
2. `commonMain/.../FrameHeader.kt`: the 5 bytes before everything, and the limits
3. `commonMain/.../MessageCodec.kt`: messages to bytes and back
4. `commonTest/.../MessageCodecTest.kt`: the normal cases
5. `commonTest/.../HostileInputTest.kt`: the attacks

## What travels over the network

```
02  00 00 00 17  {"decision":"accepted"}
|   |            |
|   |            the message, as JSON
|   length: 23 bytes
type: 2 = Answer
```

File data has the same header with type 4, followed by up to 64 KB of raw bytes instead of JSON.

**Why send the length?** TCP is a stream, like water in a pipe. It keeps the order, but not where one message ends and the next begins. The length marks the border. This is called **framing**.

## New terms

| Term | Meaning |
|---|---|
| **Protocol** | The rules for what two devices say, in which form, and in which order |
| **Frame** | One header and the data that belongs to it |
| **Serialization** | Turning an object into bytes or text. Deserialization is the way back. |
| **Codec** | Coder and decoder in one |
| **Sealed interface** | A type whose subtypes are all known. `when` must handle each one, or the code does not compile. |
| **Big-endian** | The highest byte first. The usual order in network protocols. |
| **Integer overflow** | A number grows past its limit and becomes negative |
| **Fuzzing** | Sending random input to find crashes |
| **TDD** | Test-driven development: write a failing test, make it pass, then clean up |

## If you know Flutter

| Flutter | Kotlin |
|---|---|
| `jsonDecode` and `fromJson` | `Json.decodeFromString(serializer, text)` |
| `json_serializable` with `build_runner` | `@Serializable`. The compiler plugin writes the code, with no extra command. |
| Dart 3 `sealed class` with `switch` | `sealed interface` with `when` |
| `Uint8List`, `ByteData` | `ByteArray`. A Kotlin `Byte` goes from -128 to 127, so use `and 0xFF`. |

## Three layers of defence

1. **The header** checks the type and length before memory is reserved. Its constructor is private, so an unchecked header cannot exist.
2. **The JSON parser** refuses broken text, missing fields and unknown fields.
3. **The message** checks its own values in `init`, such as negative sizes.

Every failure becomes a `ProtocolException`. The network code then has one error to handle: close the connection.

**The overflow trap:** two files, one of `Long.MAX_VALUE` bytes and one of 1 byte, add up to a *negative* number. A negative total always "fits" on the disk. So `Offer` subtracts each size from the space left and never adds them up unchecked.

## Android and desktop

The code is the same everywhere, and it is all in `commonMain`. The tests also run on the iPhone simulator, so an iPhone version can use this module as it is.

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| JSON for messages | CBOR or ProtoBuf | Easy to read while learning. The other two are still experimental in Kotlin's library. |
| Raw bytes for file data | Base64 inside JSON | It makes files a third larger, and slower |
| Unknown fields are refused | Ignoring them | Both devices must have the same version anyway. Being strict leaves less room for tricks. |
| Names are cleaned while reading | Cleaning them where they are used | Nobody can forget it, because an unsafe name never leaves the codec |
| No sockets in this module | Reading directly from the connection | Tests are fast, and need no network |

**SOLID used**
- **Single responsibility:** the header knows limits, the codec knows JSON, and a message knows its own values.
- **Encapsulation:** `OfferJson`, with its unsafe names, is private.

## Test results

Run by Claude on 23 December 2026.

| Check | Result |
|---|---|
| Protocol tests | 17 passed on each of Mac, Android (on the computer) and iPhone simulator |
| Random or damaged messages | 20,000 on each platform. No crash, and no other error than `ProtocolException`. |
| Protections removed on purpose, in a copy | 12 of 12 noticed by a test |

At first only 11 of 12 were noticed: no test failed when the check of the message length was removed. `aMessageLongerThanAnnouncedIsRefused` was added for it.

**Not tested:** two real devices talking with these messages. That comes with step 2.

## Interview questions

**1. Why does a protocol over TCP need framing?**
TCP delivers a stream of bytes without borders. A length before each message tells the receiver where it ends.

**2. Why check the length before reading?**
An attacker could announce 2 GB. Reserving that memory would crash the app before any data arrives.

**3. What is the advantage of a sealed type for messages?**
The compiler knows every case. When you add a message, each `when` that does not handle it stops compiling.

**4. How do you test code that receives untrusted input?**
Test each limit, exactly at the border and one past it. Add random input, and remove protections on purpose to check that a test fails.

**5. How does Kotlin serialization differ from Gson?**
A compiler plugin generates the code, without reflection. So it works on every Kotlin platform, and respects default values and types that cannot be null.

## Your exercise

Add a message `Ping`, which a device could send to show that it is still there.

1. Write the test first, in `MessageCodecTest`: it arrives unchanged, and its bytes are type 10 with `{}`.
2. Run `./gradlew :core:protocol:jvmTest`. It does not compile. Read why.
3. Add `Ping` to `Message.kt` and nothing else. Which files does the compiler send you to?
4. Finish it, then remove it again. The app does not need it.

# Step 2: Rules

**What it does:** decides which message may come next, and connects the messages of step 1 to the real network. One transfer can now carry up to 1,000 files. The phone still lets you choose only one: choosing several comes with step 3.

## Read the code in this order

1. `core/protocol/.../TransferState.kt`: **start here.** All the rules, in about 60 lines and without any network.
2. `core/protocol/.../TransferStateTest.kt`: every message in every state, from both sides
3. `core/domain/.../FileSender.kt` and `PeerListener.kt`: what the screens get to know

The rest is in `core/network/src/jvmCommonMain/.../transfer/`:

4. `TransferChannel.kt`: sends and receives, and asks the rules every time
5. `TlsFileSender.kt`, then `OutgoingTransfer.kt`: the phone's side
6. `FileReceiver.kt`, then `IncomingTransfer.kt`: the laptop's side
7. `FileTransferTest.kt` in `jvmCommonTest`: whole transfers over real TLS, and the attacks

## The state machine

```
BeforeOffer --Offer--> WaitingForAnswer --Accepted--> BetweenFiles --Complete--> Ended
                              |                        |       ^
                          any refusal              FileStart   |
                              |                        v       |
                              v                      InFile ---+  FileUnreadable
                            Ended                      |       |
                                                    FileEnd    |
                                                       v       |
                                              WaitingForResult-+  FileResult
```

The sender may also send `Cancel` at any time between its offer and the end.

Everything that is not in this picture ends the connection. The code lists what is **allowed**, not what is forbidden, so a trick that nobody thought of is refused too.

**Both devices run the same rules,** on what they send and on what they receive. If our own code ever sends something wrong, it fails at once on the device with the bug.

**The size is part of the rules.** `InFile` counts the bytes. A sender that offers 5 bytes cannot send 6, and cannot end the file after 4.

## One bad file does not stop the others

| What happens | This file | The other files |
|---|---|---|
| The phone cannot read it, or it changed its size | Left out | Continue |
| The SHA-256 is wrong | Deleted | Continue |
| The laptop's disk fails while writing | Deleted | Stop: the disk would probably fail again |
| The user cancels, or the connection is lost | Deleted | Stop. Files that were already saved stay. |

## New terms

| Term | Meaning |
|---|---|
| **State machine** | A fixed list of states, and for each one the events that may happen and where they lead |
| **Transition** | One step from a state to the next |
| **Pure function** | Its result depends only on its input, and it changes nothing else. `after()` returns a new state. |
| **Allowlist** | Permit the known good cases and refuse everything else |
| **Nagle's algorithm** | TCP holds back small packets to send fewer of them. `tcpNoDelay` turns it off. |
| **Lock** | Lets one thread at a time run a piece of code |

## If you know Flutter

| Flutter | Kotlin |
|---|---|
| A bloc's `on<Event>` handlers that emit states | `state.after(message)` returns the next state |
| `sealed class` states with `switch` | `sealed interface` with `when` |
| `StreamController` with `onCancel` | `channelFlow`. Cancelling the coroutine stops the work. |
| One thread per isolate, so no locks | Threads share memory, so `TransferChannel` needs a lock |

## How cancel works

A coroutine can be cancelled, but a thread that is stuck writing to the network does not notice.

1. A small helper thread tries to send `Cancel`. The laptop can then say "cancelled" and not "connection lost".
2. After half a second we stop waiting for it.
3. The connection is closed, which also frees the stuck thread.

The lock keeps `Cancel` from landing in the middle of a file's data.

## Android and desktop

The sender and receiver are shared by both, in `jvmCommonMain`. The rules are in `commonMain`, ready for iPhone.

The two systems did differ in one test. Sending 500 small files:

| | Mac | Android 17 emulator |
|---|---|---|
| With `tcpNoDelay` | 0.2 to 0.4 seconds | 0.4 seconds |
| Without it | 0.2 to 0.3 seconds | More than 20 seconds, stopped by the test |

A test on the Mac alone would never have shown this.

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| State machine without network code | `if` checks inside the sender and receiver | Every case can be tested in milliseconds, and both sides cannot drift apart |
| Each state carries its own data | One class with many nullable fields | Impossible combinations cannot exist, such as a byte count without a file |
| Rule breaks become an `IOException` in the network code | A second kind of error everywhere | Both mean the same: this connection is over |
| Version 2 only | Also supporting version 1 | No released app uses version 1, and old code is a risk |
| Continue after a bad file | All or nothing | One broken photo should not cost you the other 99 |

**SOLID used**
- **Single responsibility:** the rules, the bytes, sending and receiving are separate classes.
- **Dependency inversion:** the rules know nothing about sockets. The network code depends on them.
- **Encapsulation:** `TransferChannel` keeps the state private, so nobody can skip a rule.

## Test results

Run by Claude on 23 December 2026.

| Check | Result |
|---|---|
| Protocol tests | 23 passed on each of Mac, Android (on the computer) and iPhone simulator |
| Network tests | 47 passed on the Mac, five more times in a row. 44 passed on the Android 17 emulator. |
| Screen tests, Android build and lint, Mac app, iPhone build | All passed |
| Protections removed on purpose, in a copy | 12 of 12 noticed in the end |
| Real apps: decline a photo | Nothing saved |
| Real apps: accept a photo | Arrived with an identical SHA-256 |
| Real apps: cancel a 1.5 GB file on the way | Nothing left on the Mac, which says "cancelled on the phone" |

At first two protections were missed. Nothing checked that version 1 is refused, so `anAppWithTheOldProtocolIsRefused` was added. The other was `tcpNoDelay`, which only the Android test can notice.

**Seen once, not explained:** right after installing, typing `10.0.2.2` very fast left only `10.` in the address field. It did not happen again in 5 fresh starts. A possible cause is that the text goes through a `StateFlow` before it returns to the field, and an old value can overwrite a newer one.

**Not tested:** several files with the real apps (step 3), real devices, and Windows.

**Known limit:** if the phone cancels while the laptop is still asking, the question stays open until it is answered. That is planned for Phase 8.

## Interview questions

**1. Why use a state machine for a protocol?**
It says in one place which event is allowed when. Everything else is refused, and each combination can be tested without a network.

**2. How does a sealed type help here?**
Each state has only the data that makes sense for it, and `when` makes the compiler check that no state is forgotten.

**3. Why must the receiver check the order if your own app is the sender?**
The other device may run a changed app or have a bug. A receiver never trusts what arrives, even from a paired device.

**4. How do you cancel a coroutine that is blocked on a socket?**
Cancelling alone does not interrupt blocking code. Close the socket: the blocked call then fails, and the coroutine can end.

**5. What is Nagle's algorithm, and when do you turn it off?**
TCP waits to join small packets. That hurts when many small messages each wait for a reply, so turn it off with `tcpNoDelay`.

## Your exercise

Let the receiver send `Cancel` too, but only while a file is arriving.

1. Change the lists in `everythingElseIsRefused` first, and see it fail.
2. Change `TransferState.kt` until it passes. A message can now come from two sides: what should `allowedSide` become?
3. Undo it afterwards. The real version is planned for Phase 8, because the sender must also learn to listen while it sends.

# Step 3: Screens

**What it does:** you choose several files at once, the laptop asks one question about all of them, and both devices show the total progress and what happened to each file.

## Read the code in this order

All paths are inside `feature/transfer/src/commonMain/.../`, unless another one is given.

1. `connect/ConnectViewModel.kt`: **start with `ConnectStep`.** Each step is one thing the screen can show.
2. `ui/FileList.kt`: the list that the question and both results share
3. `connect/SendResult.kt` and `receive/ReceiveResult.kt`: the summary and the reason for each file
4. `receive/ReceiveQuestions.kt`: one question for all files
5. `app/shared/src/androidMain/.../AndroidFilePicker.kt`: Android's file chooser for several files
6. `ConnectViewModelTest.kt` in `commonTest`: the last three tests are new or changed

## New terms

| Term | Meaning |
|---|---|
| **UI state** | One immutable object that says everything the screen shows |
| **Lazy list** | Creates only the rows you can see. The others are made while you scroll. |
| **Key** | Tells Compose which item a row belongs to, so it keeps the right row when the list changes |
| **Slot** | A composable passed as a parameter. `FileList` draws the list, and the caller decides what a row looks like. |
| **Nested scrolling** | A scrolling list inside a scrolling page. When the list reaches its end, the page moves on. |
| **Plural resource** | A text with different forms for different numbers |

## If you know Flutter

| Flutter | Compose |
|---|---|
| `ListView.builder` | `LazyColumn` with `items` |
| `itemBuilder` | A slot, such as `row: @Composable (T) -> Unit` |
| "Vertical viewport was given unbounded height" | The same mistake in Compose: "infinity maximum height constraints" |
| `SizedBox(height: …)` around the list | `Modifier.heightIn(max = …)`. Short lists stay short. |
| `Intl.plural` | `<plurals>` with `pluralStringResource` |
| `file_picker` with `allowMultiple` | `OpenMultipleDocuments` |

## Why the list needs a maximum height

A scrolling page tells its children: "be as tall as you like". A lazy list has to know how much is visible, or it would create every row. Without a limit, Compose stops with an error.

The limit is 272 dp, which cuts the fifth row in half. At first it was 240 dp. Exactly four rows fitted, and nothing on the screen showed that 496 more files followed.

## Small decisions that help the user

- **Failed files come first.** With 500 files, you should not have to search for the one that failed.
- **The whole name is shown,** on several lines if needed. A shortened name could hide the ending of `photo.jpg.exe`.
- **The laptop shows the saved name,** such as `clip (2).bin`.
- **Cancel says that files stay.** Files that arrived before you cancelled are not deleted.
- **One file still looks simple.** The list only appears when there is more to say.

## Android and desktop

The screens are the same code. Only choosing files differs: Android opens its own chooser, and the app can read only what you pick. Choosing files on the laptop comes later, when laptops can send.

## Design choices

| Choice | Rejected | Why |
|---|---|---|
| One Accept for all files | A question per file | 500 questions would be useless |
| The view model sorts the results | Sorting in the composable | Composables only draw, and this can be tested without a screen |
| The limit of 1,000 is checked before sending | Letting the sender fail | The user gets a clear message |
| `FileList` with a slot | Three similar lists | The question and both results differ only in their text |
| `FileList` stays in the transfer feature | Putting it in the design system | No other feature shows files |
| The position is the key | The file name | Two files can have the same name, and the list never changes while it is shown |

## Test results

Run by Claude on 23 December 2026, with the Android 17 emulator and the Mac app.

| Check | Result |
|---|---|
| View model tests | 20 passed on each of Mac, Android (on the computer) and iPhone simulator |
| Core tests, Android build and lint, Mac app, iPhone build | All passed |
| Protections removed on purpose, in a copy | 5 of 5 noticed by a test |
| Four files, one deleted from the phone after it was offered | The other three arrived with identical SHA-256. Both devices list the missing one first. |
| 500 files | 500 of 500 identical, in about 4 seconds |
| Cancel during the last of four files | The first three stayed. Nothing was left of the fourth. |
| Same names again | Saved as "(2)". Nothing was replaced. |
| Dark theme with text at 150% on the phone | Progress is readable, nothing cut off |
| Mouse wheel in a list of 1,000, in a temporary test | Scrolls. Only 5 rows existed at the start. |

**Slow point:** with 500 files, the phone shows "Preparing…" for a few seconds, because it opens each one to read its name and size.

**Not tested:** real devices, Windows, a screen reader, and choosing more than 1,000 files in the real app (only in a unit test).

## Interview questions

**1. What is the difference between `Column` and `LazyColumn`?**
`Column` creates all its children at once. `LazyColumn` creates only the visible ones, so it suits long lists.

**2. Why can't you put a `LazyColumn` in a scrolling `Column` without a height limit?**
The parent offers unlimited height, so the lazy list cannot know what is visible. Give it a maximum height, or make the whole page one `LazyColumn`.

**3. What are keys in a lazy list for?**
They connect a row to its item. When items move or disappear, state such as an open menu then stays with the right one. Keys must be unique.

**4. Why model a screen as a sealed type and not as several booleans?**
Three booleans allow eight combinations, and most make no sense. A sealed type has only the valid states, and `when` makes the compiler check them all.

**5. What is a slot API?**
A composable that takes other composables as parameters. It decides the layout, and the caller decides the content. `Button` and `Scaffold` work this way.

## Your exercise

Show how many files failed, for example "2 files failed", above the list on the phone.

1. Add a plural text to `strings.xml`.
2. Show it in `SendResult.kt`, only when at least one file failed.
3. What does a screen reader announce now: the summary, your text, or both? Look at `announced()` in the design system.
