# Phase 8: Progress, speed and cancel

| Step | Status |
|---|---|
| 1. Speed and time left | Built, waiting for review |
| 2. The question closes when the sender leaves | Built, waiting for review |
| 3. The receiver can cancel | Built, waiting for review |
| 4. Many small files faster | Built, waiting for review |

# Step 1: Speed and time left

**What it does:** both devices show a line such as "4.1 MB/s, about 20 seconds left" while files move, and the bar glides instead of jumping. If nothing moves any more, the line says "0 B/s". The protocol did not change.

## Read the code in this order

All in `feature/transfer/src/commonMain/.../`:

1. `speed/SpeedMeter.kt`: the calculation. **The most important file of this step.**
2. `speed/RoughTime.kt`: from "41.3 seconds" to "about 45 seconds"
3. `speed/SpeedText.kt`: from numbers to words
4. `send/SendViewModel.kt`, function `send`: `collectLatest`
5. `receive/ReceiveViewModel.kt`, `init`: the same, with one difficulty more
6. `core/designsystem/.../LabeledProgressBar.kt`: the smooth bar

Then the tests: `SpeedMeterTest`, and the speed tests in both view model tests.

## Speed is an average, but of what?

The speed at one instant is useless: Wi-Fi sends in bursts. The average since the start is also wrong, because it hardly notices a change after ten minutes. So the meter uses a **sliding window**: it remembers the last seconds and forgets the rest.

```
speed = (bytes now - bytes 5 seconds ago) / 5 seconds
```

## One window was not enough

At first, speed and time left used the same 5 seconds. All tests passed. Then the real phone showed this, in a transfer that had about 30 seconds left:

| Moment | Speed | Time left on the screen |
|---|---|---|
| Normal | 4.6 MB/s | 35 seconds |
| The Wi-Fi slows down | 1.5 MB/s | **2 minutes** |
| Normal again | 4.3 MB/s | 25 seconds |

The speed was right. The time left was not, because a short dip says little about the next minutes. Now there are two windows:

| Number | Window | It answers |
|---|---|---|
| Speed | 5 seconds | What is happening now? |
| Time left | 20 seconds | What will probably happen? |

In the second run the speed fell to 342 KB/s, and the time left stayed at 20 seconds. The real rest took about 27 seconds.

**The price:** when the Wi-Fi becomes slow for good, the time left needs up to 20 seconds to notice.

## When no event arrives

Progress comes from the network code, up to 10 times per second. If the connection hangs, **no event comes**, so nobody recalculates, and the screen would show "4 MB/s" until the connection is given up after 30 seconds.

So the view model goes on measuring after each event:

```kotlin
do {
    val speed = measure(progress)
    show(speed)
    delay(REFRESH)
} while (speed?.bytesPerSecond != 0L)
```

This loop must stop as soon as a newer event arrives. That is exactly what `collectLatest` does:

```kotlin
sender.send(...).collectLatest { event -> ... speedMeter.follow(event.progress) { ... } }
```

| Operator | When a new value comes while the old one is still being handled |
|---|---|
| `collect` | Waits until the old one is finished. Here, the loop would block all later events. |
| `collectLatest` | Cancels the old one and starts with the new one |

The code before the first suspension point always runs, so `Finished` is never lost: `show` does not suspend.

## The trap on the receiving side

The listener also reports "the Wi-Fi is gone". With `collectLatest`, that event would cancel the measuring, exactly when nothing moves any more. So it takes another way:

```kotlin
events()
    .onEach { if (it is NetworkChanged) onNetworkChanged(it) }
    .filterNot { it is NetworkChanged }
    .catch { ... }
    .collectLatest(::onEvent)
```

A test covers it: `showsTheSpeedAndNoticesWhenTheNetworkIsGone`.

## Testing time without waiting

`SpeedMeter` receives its clock through the constructor. The tests use `TestTimeSource`, so 25 seconds pass in no time:

```kotlin
clock += 5.seconds
```

In the view model tests, `delay` and the clock must agree. `TestCoroutineScheduler` gives both: `scheduler.advanceTimeBy(10.seconds)` moves the delays, and `scheduler.timeSource` is the clock.

**Why not `Clock.System.now()`?** The user or the network can set the wall clock back during a transfer, and the speed would be negative. `TimeSource.Monotonic` only goes forward.

## Smooth, and still cheap

```kotlin
val shown by animateFloatAsState(fraction, ...)
LinearProgressIndicator(progress = { shown })
```

Compose has three phases: **composition** (what is there), **layout** (where it is) and **drawing**. The animation changes `shown` in every frame. Because it is read **inside the lambda**, only the drawing runs again. With `progress = shown`, the function would recompose 60 times per second.

The speed text changes only once per second. That saves work too, but the real reason is that nobody can read faster numbers.

## New terms

| Term | Meaning |
|---|---|
| **Sliding window** | An average of the last seconds only |
| **Monotonic clock** | A clock that only goes forward |
| **Virtual time** | In tests, `delay` jumps ahead instead of waiting |
| **Deferred read** | Reading a state in a later phase, usually in a lambda, so fewer phases run again |

## If you know Flutter

| Flutter | Here |
|---|---|
| `switchMap` from RxDart | `collectLatest`, `flatMapLatest` |
| `TweenAnimationBuilder` | `animateFloatAsState` |
| `AnimatedBuilder` with a small child, `RepaintBoundary` | Read the state in a lambda |
| `Stopwatch` | `TimeSource.Monotonic` |
| `fakeAsync` | `runTest`, `TestCoroutineScheduler` |

## Android and desktop

There is no difference. Everything in this step is in `commonMain`, and the unit tests run on Android, desktop and iOS.

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| Measure in the feature module | In the network code | Speed is for the eyes. The network code only reports facts. |
| Two windows | One | See above |
| Nothing in the first 2 seconds | An early guess | The first numbers are often far off. The line keeps its place, so the button does not jump. |
| "about 45 seconds" | "43 seconds" | It is an estimate, and it should look like one |
| Rounds up | Rounds down | Finishing early is a nicer surprise |
| `viewModel { SendViewModel(get(), get()) }` | `viewModelOf(::SendViewModel)` | `viewModelOf` asks Koin for every parameter and ignores default values, such as the clock |

## What was tested

- **Unit tests:** 14 new ones, all on Android, desktop and iOS. Then 11 deliberate mistakes in a copy of the code, and the tests noticed each one.
- **Emulator receives** 66 MB at about 2 MB/s. The sender was frozen for a while: the phone showed "0 B/s", and went on afterwards. The files were identical.
- **Emulator sends, Mac receives** 60 MB: both showed about the same speed, also on the Devices screen of the emulator.
- **Real phone (Android 16) receives** 200 MB over Wi-Fi, twice. See the table above.
- **Double text size and dark theme:** the text was not centred when it needed two lines. Fixed.
- **iPhone simulator:** the app builds and starts. It cannot transfer files yet, so the new line is not visible there.
- **Not tested:** Windows, TalkBack, and sending from the Mac app with its new line. It is the same code as on Android.

**Known limits:** if the sender cannot read a large file, its bytes are skipped, and the speed is too high for some seconds. After a long pause, the time left is too long for up to 20 seconds.

## Interview questions

**1. What is the difference between `collect` and `collectLatest`?**
`collect` handles every value to the end, one after the other. `collectLatest` cancels the work for the old value when a new one arrives. It fits when only the newest value matters.

**2. How do you calculate the time left of a download?**
Bytes left divided by an average speed. I use a sliding window, so the number follows real changes, and a longer window for the time left than for the speed, so short dips do not make it jump.

**3. How do you test code that depends on time?**
I inject the clock and use virtual time. The test moves the clock itself, so it is fast and never flaky.

**4. How do you animate without needless recomposition?**
I read the animated value as late as possible, in a lambda that runs during layout or drawing. Then the composable itself does not run again.

**5. Why a monotonic clock and not the date and time?**
The wall clock can jump, for example when it is synchronized. Durations need a clock that only goes forward.

## Exercise

Show the **average speed of the whole transfer** in the result, such as "Sent 3 files, 4.1 MB/s on average". Think first: which class knows when the transfer started? Write the test with a fake clock before the code.

# Step 2: The question closes when the sender leaves

**What it does:** the Mac asks "Accept photo.jpg?", and the sender presses Cancel. The question now closes at once, and the Mac shows "Nothing was saved. Cancelled by the sender". Before, it stayed open for up to 2 minutes, and every new offer was answered with "busy". The protocol did not change.

## Read the code in this order

1. `core/network/src/jvmCommonMain/.../transfer/FileReceiver.kt`, function `decide`. **The most important function of this step.**
2. The same file, `isAccepted` and `awaitStart`
3. `IncomingTransfer.kt`, function `receive`: the first message now comes from outside
4. `core/protocol/.../TransferState.kt`: which message is allowed when. It did not change.
5. `FileTransferTest.kt`, the part "A sender that leaves, or misbehaves, while the user decides"

## The problem

The sender did send `Cancel`. But nobody was reading. The receiver only waited for the user, and looked at the connection again after the answer.

So the receiver must wait for **several things at once**:

```kotlin
merge(
    flow { emit(shouldAccept(...)) },               // the user answers
    flow { untilRemoved(peer); emit(false) },       // the device is removed
    flow { nextMessage.await(); emit(false) },      // new: the sender leaves
).first()
```

`first()` takes the first result and **cancels the others**. When the question is cancelled, the view model removes it from the screen in its `finally` block. The view model did not need any change.

## A read that cannot be taken back

`nextMessage` is a read that has already started:

```kotlin
val nextMessage = async { channel.receiveMessageOrNullWhenLost() }
```

A coroutine that waits in `delay` can be cancelled. A thread that waits in `input.read()` can not: it does not know about coroutines. This creates a question for each ending:

| The user | What happens to the read |
|---|---|
| Accepts | We keep it. The next message is the start of the first file, and this same read delivers it. |
| Declines | We send the answer and close the socket. That is the only thing that wakes the thread. |
| Is too late, because the sender left | It is already finished |

There must never be two reads at the same time on one connection. Each would get a part of the bytes.

## What may arrive before the answer?

Only `Cancel`, or the end of the connection. `TransferState` already knew this rule. So a sender that starts the file without waiting is treated like a broken connection: the question closes, and nothing is saved. Before this step, such data simply waited in the buffer until the user answered.

## Two time limits on one read

The user has 2 minutes, but a sender that is silent during a transfer is given up after 30 seconds. The socket has only one limit, and a new value counts **only for the next read**. The read that began with the long limit keeps it.

So the first message after a yes gets its own limit with a coroutine: `withTimeoutOrNull(idleTimeout) { firstMessage.await() }`. After that, the socket gets the short one.

## A bug that a sabotage check found

After writing the code, I break it on purpose in a copy, to see whether the tests notice. One mistake was not noticed, although a test existed for it. The reason was a real bug:

```kotlin
connection.setIdleTimeout(idleTimeout)   // throws when the socket is already closed
```

When the other side **resets** the connection, Java closes our own socket too. Then this line threw an exception, and the report to the user was skipped: the question disappeared without a reason. Now there is a test with a real reset, and the line runs only after the first file has started.

**The lesson:** a test that passes is not enough. It must also fail when the code is wrong.

## What still takes 2 minutes

If the sender's Wi-Fi disappears, or its battery dies, **no message arrives at all**. For the receiver, that looks the same as a sender who is waiting patiently. So the 2-minute limit stays. A fix would need "are you still there?" messages, which would change the protocol.

## New terms

| Term | Meaning |
|---|---|
| **Race** | Two things happen at almost the same time, and the result depends on which one is first |
| **Blocking read** | The thread sleeps until data arrives. Coroutine cancellation does not wake it. |
| **`async` / `Deferred`** | Work that has started, and whose result you collect later |
| **FIN** | "I am done": a normal end of a TCP connection |
| **RST (reset)** | "This connection does not exist any more": a hard end |
| **Half-open connection** | One side is gone, and the other one does not know |

## If you know Flutter

| Flutter | Here |
|---|---|
| `Future.any([...])` | `merge(...).first()`, or `select` |
| The futures that lost keep running | The flows that lost are cancelled |
| `Completer` | `CompletableDeferred` |
| `socket.listen` with callbacks | A blocking read in its own coroutine |

The second line is the big difference: structured concurrency cleans up after the race.

## Android and desktop

The code is the same. The TLS libraries are not: Java has its own, Android uses Conscrypt. They behave differently when a connection breaks, so the same tests run on the Mac, on Android 10 and on Android 17.

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| One read that is used again | Reading with a short time limit in a loop | No delay, and no risk of losing half a message at the limit |
| `merge(...).first()` | `select` | It was already there for two events, and a third one fits |
| Say why the question closed | Close it silently | A question that disappears under your finger is confusing |
| Say nothing when you removed the device | The same message | You did it yourself, so it is no news |

## What was tested

- **Unit tests:** 6 new ones: cancel, lost connection, reset, a sender that does not wait (4 kinds), a silent sender, and one that stays after a no. Then 7 deliberate mistakes in a copy. In the end the tests noticed all 7, after two of them had shown gaps.
- **Device tests** of the network module on Android 10 and Android 17
- **Emulator sends, Mac asks:** Cancel, Decline, Accept, and stopping the sending app. Each time the Mac was free again at once.
- **Mac program sends, emulator asks:** the program was killed. The question closed, and the next offer worked.
- **Not tested:** Windows, and the real phone in this step

## Interview questions

**1. How do you wait for the first of several events with coroutines?**
With `select`, or by merging flows and taking `first()`. The losers must be cancelled. Structured concurrency does that when they are children of the same scope.

**2. Why does cancelling a coroutine not stop a blocking read?**
Cancellation is cooperative. A blocked thread never checks for it. Closing the socket makes the read fail, and that ends it.

**3. The other device loses power. When does your app notice?**
Not by itself. TCP sends nothing when nobody has data. You need a time limit, or a heartbeat.

**4. What is the difference between FIN and RST?**
FIN is a normal end: everything sent before still arrives. RST is a hard end, and data that was not read yet can be lost.

**5. How do you know that your tests are good?**
I break the code on purpose and check that a test fails. This is called mutation testing. There are tools for it, such as Pitest.

## Exercise

Write `isAccepted` again with `select` and `onAwait` instead of `merge`. Then think: who cancels the losers in your version?

# Step 3: The receiver can cancel

**What it does:** the receiving device now has a Cancel button under the progress. Files that are already complete stay. The unfinished one is deleted. The receiver shows "You cancelled", and the sender shows "Cancelled on the other device".

**The protocol changed**, so its version is now 3. A device with version 2 is refused, so both need the new app.

## Read the code in this order

1. `core/protocol/.../TransferState.kt`, function `canBeCancelledBy`: the new rule
2. `core/network/src/jvmCommonMain/.../transfer/OutgoingTransfer.kt`, functions `sendFiles` and `listen`. **The most important part of this step.**
3. `transfer/FileReceiver.kt`, functions `cancel` and `cancellable`
4. `transfer/IncomingTransfer.kt`, function `cancel`
5. `transfer/TransferChannel.kt`, function `skipUntilClosed`
6. `receive/ReceiveSection.kt` and `ReceiveViewModel.kt`: one button and one line
7. `FileTransferTest.kt`, the parts "The receiver cancels" and "A receiver that misbehaves"

## The rule

| Moment | Sender may cancel | Receiver may cancel |
|---|---|---|
| Before the offer, or after the end | No | No |
| While the user decides | Yes | No. The receiver has an answer for that: "declined". |
| While files move | Yes | **Yes (new)** |

Both devices use the same `TransferState`, so they can never disagree about it.

## The sender must listen while it talks

Before, the sender worked like this: send a whole file, **then** read the confirmation. A `Cancel` in the middle of a 2 GB film would have been read only after the film.

Now two coroutines share one connection:

```kotlin
coroutineScope {
    launch { listen(channel, connection) }   // reads all the time
    try {
        /* sends the files */
    } finally {
        connection.abort()                   // the only thing that ends the listening
    }
}
```

TCP is **full duplex**: both directions work at the same time, so this is allowed. There is still only one reader and one writer. Two readers would steal bytes from each other.

The confirmations go from the reader to the writer through a coroutine `Channel`:

```kotlin
is FileResult -> confirmations.send(message)
Cancel -> { isCancelledByReceiver = true; throw IOException(...) }
```

On `Cancel`, the reader closes the socket. That matters: the writer may be **stuck in `write()`**, because the network is slow, and it cannot look at a flag there.

## Silence became normal

If one thread always reads, the 30-second limit of the socket is wrong. During a film of 10 minutes, the receiver has nothing to say.

So the socket has no limit while sending. Only the wait for a **confirmation** has one:

```kotlin
withTimeoutOrNull(idleTimeout) { confirmations.receive() }
```

A limit must belong to something that really should happen.

## How the receiver stops

`cancel()` is called from the main thread, so it may not touch the network. It only completes a `CompletableDeferred`. A waiting coroutine does the rest:

1. Send `Cancel`.
2. Give the sender 1 second to stop.
3. Close the connection, whether the sender has reacted or not.

Step 3 is the reason why Cancel also works when the sender is frozen. **Never let a Cancel button depend on the other side.**

## Why the receiver goes on reading after a cancel

This looks strange: the transfer is over, but `skipUntilClosed` reads the rest and throws it away.

If you close a socket while unread data is waiting, the system sends an **RST** and not a normal end. An RST can destroy data that is still on the way in the other direction, including our `Cancel`. The sender would only see "connection lost".

So we let the sender close first. The 1-second limit makes sure that this ends.

## New terms

| Term | Meaning |
|---|---|
| **Full duplex** | Both directions of a connection work at the same time |
| **Channel (coroutines)** | A queue between two coroutines |
| **`CompletableDeferred`** | A result that you set yourself, once |
| **Draining** | Reading the rest of a connection only to throw it away |
| **Graceful shutdown** | Ending politely, with a time limit for the polite part |

## If you know Flutter

| Flutter | Here |
|---|---|
| `Completer` | `CompletableDeferred` |
| `StreamController` with one listener | `Channel` |
| `CancelToken` from Dio | Closing the socket. Dio does the same inside. |
| `socket.listen` and `socket.add` at the same time | A reading coroutine and a writing one |

## Android and desktop

The code is the same. The same tests run with both TLS libraries, on the Mac, on Android 10 and on Android 17.

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| A `Cancel` message | Only closing the connection | The sender can say what happened. "Connection lost" would make people try again. |
| No question "Are you sure?" | A dialog | Finished files stay, and sending again is easy |
| New version 3 | Accepting version 2 as well | The app is not published yet, so nobody needs the old one |
| `CancelledBySender` and `CancelledByReceiver` | One `Cancelled` | The text must say who did it |
| `cancelReceiving()` without an id | A transfer id | There is only one incoming transfer at a time |

## What was tested

- **Unit tests:** 12 new ones. One cancels 40 times at random moments, from both sides. After each time, both devices must be ready again.
- **Attacks from a receiver:** cancelling before the answer, confirming a file too early, sending its own file or data, an unknown message, and never confirming. The sender stops each time.
- **12 deliberate mistakes** in a copy. The first time, the tests missed three:
  - Reading the rest after a cancel: my test sent only 300 bytes. With 64 KB pieces, like in the real app, it notices.
  - The connection between listener and receiver had no test. Now it has one.
  - The third "mistake" removed a line that nobody needed. So the line is gone.
- **Device tests** of the network module on Android 10 and Android 17
- **Mac program sends, emulator cancels** during the second of 3 files
- **Emulator sends, Mac app cancels** on an almost stopped network, so the sender was stuck in `write()`
- **Emulator sends and cancels itself**, because the sender was rebuilt
- **Not tested:** Windows, the real phone (not connected), TalkBack, and the iPhone app on its simulator. The shared code compiles for iOS, and its unit tests pass.

**Known limit:** if you press Cancel in the last moment, the last file may already be saved. Then the result says "Saved", because that is the truth.

## Interview questions

**1. How do you cancel a transfer from the side that receives?**
The receiver sends a cancel message, and the sender must read while it writes. I use two coroutines on one socket, one for each direction. After a short time limit, the receiver closes the connection anyway.

**2. What is a graceful shutdown?**
Tell the other side, give it a little time, then stop in any case. Without the message, the other side has to guess. Without the limit, one frozen device blocks the other.

**3. Why can closing a socket destroy data that you have already sent?**
If unread data is waiting, closing sends an RST. The other side may then throw away what it has not read yet. So read to the end first, or let the other side close.

**4. When do you use a `Channel` and when a `Flow`?**
A `Channel` hands each value to exactly one receiver, so it fits between two coroutines. A `Flow` describes a stream that starts when somebody collects it.

**5. You change a protocol. What about old versions?**
Both sides exchange their version first. Either the new one also speaks the old version, or it refuses clearly. I refuse, because the app is not published yet.

## Exercise

Show "Cancelling…" on the receiver between the tap and the end, and disable the button. Think first: which class knows that a cancel is running, and what happens if the transfer finishes in that moment? Start with a view model test.

# Step 4: Many small files faster

**What it does:** sending 200 small photos no longer feels slow, in both directions.

| 200 files of 20 KB, emulator and Mac | Before | After |
|---|---|---|
| Android receives, no network delay | about 6 s | about 4 s |
| Android receives, 20 ms delay each way | 15 s | 4 s |
| Android sends | 21 s | 2.3 s |

**The protocol changed** again, but still as version 3, because version 3 was never published.

## Read the code in this order

1. `core/protocol/.../TransferState.kt`: `MAX_UNCONFIRMED_FILES` and `afterConfirmation`
2. `core/network/src/jvmCommonMain/.../transfer/SavingFile.kt`: one file that is saved in its own coroutine. **The most important file of this step.**
3. `transfer/IncomingTransfer.kt`: `prepareFiles`, `receiveFiles` and `confirmFiles`
4. `transfer/OpeningFile.kt`: the same idea for the sender
5. `transfer/OutgoingTransfer.kt`, `sendFiles`
6. `core/storage/src/androidMain/.../MediaStoreSink.kt`: names on Android
7. `core/storage/src/jvmMain/.../FolderSink.kt`: one changed line, and a real bug

## Measure first

Phase 7 said: "The time goes into Android's list of files, not into the network." That was a guess, and only half true. I put timers in a copy of the app:

| Per file, while receiving | Time |
|---|---|
| Create it, and give it its name | about 25 ms |
| Wait for the next file, no network delay | about 6 ms |
| Wait for the next file, 20 ms delay each way | about 55 ms |
| Write the data | almost nothing |

So there were two problems: waiting for the network, and waiting for Android. Later the real app showed a third one: Android needs about 0.1 seconds to open a file that comes from the file picker.

**The lesson:** all three are waiting, not computing. Waiting can overlap.

## Do not wait after every file

Before: send a file, wait for "saved", send the next one. Each file cost one trip there and back.

Now the sender goes on, and the confirmations arrive a little later. This is called **pipelining**. But there is a limit of 8 files without a confirmation, a **sliding window**. Without it, a bad sender could give the receiver endless work.

`TransferState` checks the limit on both sides:

```kotlin
message == FileStart(nextFile) && unconfirmed < MAX_UNCONFIRMED_FILES -> InFile(...)
```

The state `WaitingForResult` is gone. A number, `unconfirmed`, replaced it.

## Each file has its own coroutine

```kotlin
create().use { file ->
    opened.complete(file)           // the data can come now
    val failure = ending.await()    // wait until all data is there
    if (failure == null) file.finish()
}
```

The data is still written by one reader, in order. Only the slow steps before and after overlap.

**Why does the coroutine own the file?** If the transfer ends early, the scope cancels this coroutine, and `use` deletes the incomplete file. There is no list of open files that somebody could forget to clean up.

## Faster code, new danger: lost files

Saving at the same time needs a promise: two files with the same name never replace each other. A new test saves 40 files called `note.txt` at once. **It failed on two of three systems**:

| System | What happened | Solution |
|---|---|---|
| Android 17 | Only 12 of 40 files were left. Android checks whether a name is free, and then takes it. Another file can come between. | A random name until the file is complete. Then a lock: one file at a time gets its real name. |
| Mac | Some files were replaced. `REPLACE_EXISTING` in Java deletes first and then moves. | `ATOMIC_MOVE`: one step, with no gap |
| Android 10 | Correct, because its database refuses the same name twice. But my first solution for Android 17 lost files here. | The real name from the start, as before |

This mistake has a name: **check-then-act**, or TOCTOU ("time of check to time of use"). It is one of the most common bugs in programs that do things at the same time.

## New terms

| Term | Meaning |
|---|---|
| **Round trip (RTT)** | The time for a message there and the answer back |
| **Latency and throughput** | How long one thing takes, and how many things are done per second |
| **Pipelining** | Sending the next request before the answer to the last one |
| **Sliding window** | A limit for how much may be unconfirmed. TCP does the same with bytes. |
| **Prefetching** | Starting a slow step early, before the result is needed |
| **Atomic** | It happens completely or not at all, and nobody sees a state in between |

## If you know Flutter

| Flutter | Here |
|---|---|
| `Future.wait` for overlapping waits | `async` in a `coroutineScope` |
| Dart code in one isolate runs on one thread | Coroutines on `Dispatchers.IO` run on many threads, so shared data needs protection |
| `Lock` from the `synchronized` package | `synchronized`, or `Mutex` in suspending code |

Check-then-act also exists in Dart: another task can run at every `await`.

## Design choices

| Choice | Instead of | Why |
|---|---|---|
| Overlap the slow steps | Several connections | One connection needs one handshake, one state and one cancel |
| Confirmations in the order of the files | A file number in each one | No change of the message, and the sender only needs a queue |
| 8 unconfirmed files, 4 created ahead, 8 opened ahead | More | With 4 to 8 at once, a measurement showed most of the gain |
| Naming under a lock | A lock for the whole file | Only the naming is dangerous |
| Packing small files into one ZIP | Not done | One damaged byte would break all files, and nothing could be saved before the end |

## What was tested

- **Unit tests:** new ones for slow saving, slow opening, results in another order, a file that cannot be created or was deleted meanwhile, a lost connection after a complete file, and 40 files with the same name at once
- **Attack:** a sender that ignores the limit is stopped. The 8 correct files stay.
- **17 deliberate mistakes** in a copy. Two were not noticed at first: errors while creating and while opening a later file. Without that code, the transfer would hang. Both have a test now.
- **Device tests:** saving on Android 10, 15 and 17, transfers on Android 10 and 17. In the last run on Android 17, the 3 tests that search for devices failed, because the emulator had no Wi-Fi. They passed there earlier the same day, and on Android 10 with the final code. The search did not change.
- **Real apps:** 200 files from the Mac to the emulator and back, all with the same SHA-256
- **Not tested:** Windows, and the real phone (not connected). The emulator is not a phone, so the numbers there will be different.

**Known limit:** if the connection is lost, up to 8 files can be saved on the receiver while the sender says "connection lost" for them. Sending them again only creates copies. The other direction is safe: what the sender calls "sent" is really saved.

## Interview questions

**1. Many small files are slower than one big file of the same size. Why?**
Each file has fixed costs: a round trip, creating, naming. With small files, these costs are larger than the data itself. So I overlap them instead of making the network faster.

**2. What is a sliding window for?**
The sender does not wait after each item, but it may only be a limited number ahead. That hides the latency, and still protects the receiver.

**3. What is a check-then-act bug?**
A program checks something and acts on it later, but the world changes in between. The solution is one atomic operation, or a lock around both steps.

**4. How do you make sure that no file stays open when something fails?**
One coroutine opens and closes it with `use`. Structured concurrency cancels that coroutine whenever the transfer ends, so there is one place for the clean-up.

**5. How do you start when something is slow?**
I measure before I change anything. My first explanation was only half right, and the slowest part was in a direction that nobody had complained about.

## Exercise

Change `FILES_CREATED_AHEAD` to 1, 4 and 16, and run `slowSavingDoesNotAddUp` each time. Write down the times. Why does the number stop helping at some point?
