# Project rules

These rules apply to every change in this project.

The app sends files directly between Android phones and Windows/Mac laptops on the same Wi-Fi. It is built with Kotlin Multiplatform (KMP) and Compose Multiplatform (CMP). The owner is building it to learn both and to prepare for interviews, so explaining the code matters as much as writing it.

- Plan and phases: [docs/PLAN.md](docs/PLAN.md)
- Why the plan looks this way: [docs/PROMPT_REVIEW.md](docs/PROMPT_REVIEW.md)

## 1. Permission

- **Only the owner commits and pushes.** Never run a git command that changes anything: commit, push, branch, merge, reset, stash or tag. Reading with `git status`, `git log` and `git diff` is fine.
- Work on one phase at a time. Do not start a phase until the owner approves it.
- Ask before adding a library, deleting a file the owner wrote, or changing the scope, the protocol or the module structure.
- Never commit, print or hard-code secrets. Check that new local-only files are covered by `.gitignore`.

## 2. How each phase runs

1. **Explain first.** Say what will be built, which files will change, and any new concept in plain words. Compare with Flutter when it helps.
2. **Wait for approval.**
3. **Build in small steps** that can each be reviewed in about 15 minutes.
4. **Test it yourself.** Run the tests and builds, then use the app on the Android emulator and the Mac. Open the iPhone simulator when shared UI changes. Report what was really seen, including failures and anything not checked. Ask the owner to test only when it needs a real device or their opinion.
5. **Write `docs/learning/phase-XX.md`** with:
   - what was built, and a short tour of the files in reading order
   - definitions of new terms
   - how it works on Android and on desktop
   - which design choices were made, and what was rejected
   - 5 interview questions with short answers
   - one small exercise for the owner to code alone
6. **Stop for review.** Suggest a commit message, but do not commit.

## 3. Architecture

- Dependencies point inward: UI → domain ← data. Domain code knows nothing about Compose, Android, sockets or databases.
- Each screen has one immutable `UiState`, exposed by its view model as a `StateFlow`. Events go up, state comes down.
- Composables only draw state and report events. No business logic, file access or networking in a composable.
- Put code in `commonMain` first. Move it to a platform source set only when it needs a platform API.
- Prefer an interface plus dependency injection for platform services. Use `expect`/`actual` only for small, simple differences.
- Feature modules never depend on each other.
- Create a module only in the phase that needs it.

## 4. OOP and SOLID

Apply these where they solve a real problem. An interface with one implementation is justified only by a platform difference, a test, or a module boundary.

| Principle | In this project |
|---|---|
| Encapsulation | Keep mutable state private. Expose read-only types. |
| Abstraction | Callers use `DeviceDiscovery`, not `NsdManager` or JmDNS. |
| Polymorphism | Android and desktop discovery are swapped without changing callers. |
| Composition over inheritance | Combine small classes. Avoid base classes such as `BaseViewModel`. |
| Single responsibility | `FileHasher` hashes. It does not also save files or update the UI. |
| Open/closed | A new platform adds an implementation; existing callers stay unchanged. |
| Liskov substitution | Every implementation passes the same contract tests. |
| Interface segregation | Separate `FileSource` and `FileSink`, not one large `FileManager`. |
| Dependency inversion | Use cases receive interfaces through their constructors. |

## 5. Kotlin and Compose

- Use `val`, immutable data classes, and sealed types for states and errors. Avoid `!!`.
- Use structured concurrency. Never use `GlobalScope`. Inject dispatchers so tests can control them.
- Always rethrow `CancellationException`.
- Close every socket and stream, including on failure or cancel. Close TLS sockets off the main thread, because closing sends data.
- Hoist state. Collect flows with the lifecycle in mind. Give lazy list items stable keys.
- Put user-visible text in Compose resources, not in code.
- Every screen handles loading, empty, error and success. Support dark theme, large text and screen readers.
- Names say what something does. Comments explain why, never what.
- Keep versions only in `gradle/libs.versions.toml`.

## 6. Security

- TLS 1.3 only, with both devices showing certificates. Accept only the exact key saved during pairing. Never add a trust manager that accepts everyone; the pairing connection is the one exception, and it can do nothing except pair.
- Treat everything from the network as hostile: check length limits, counts, sizes, offsets and names before using them.
- Never use a received file name as a path. Clean it, then confirm that the final path is inside the save folder.
- Save nothing before the receiver accepts, except when resuming an accepted transfer.
- Use established crypto libraries. Never invent encryption.
- Never log keys, pairing codes, tokens or full file paths.

## 7. Files and performance

- Stream in chunks. Never load a whole file into memory.
- Do file and network work off the main thread.
- Limit progress updates to about 10 per second.

## 8. Testing

- Unit-test domain, protocol and view model code in `commonTest`.
- Prefer small hand-written fakes to mocks.
- Every bug fix starts with a test that fails.
- Security rules need tests for the attack, not only for the normal case.

## 9. Done means

- It builds on Android and desktop, and shared code still compiles for iOS.
- Tests pass, and Claude has run the phase's manual test on virtual devices.
- The learning note is written.
- No dead code, leftover template code, unexplained TODOs or secrets.
