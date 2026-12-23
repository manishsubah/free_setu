# Free Setu

Send files directly between Android phones and Windows or Mac laptops on the same Wi-Fi. No cloud, no account.

Built with Kotlin Multiplatform and Compose Multiplatform. **Early development:** a phone can send files to a laptop when you type its address. Pairing and finding devices come later.

## Run

Android: open the project in Android Studio, then run `androidApp`.

Desktop:

```bash
./gradlew :app:desktopApp:run
```

## Test

```bash
./gradlew :core:designsystem:jvmTest :core:domain:jvmTest :core:protocol:jvmTest :core:storage:jvmTest :core:network:jvmTest :feature:devices:jvmTest :feature:settings:jvmTest :feature:transfer:jvmTest :feature:transfer:testAndroidHostTest :app:shared:jvmTest :app:shared:testAndroidHostTest
```

With an Android emulator running:

```bash
./gradlew :core:network:connectedAndroidDeviceTest
```

## Modules

| Module | Job |
|---|---|
| `app/androidApp`, `app/desktopApp`, `app/iosApp` | Small launcher for each platform |
| `app/shared` | Navigation. Joins the modules and chooses the real classes for each platform |
| `feature/devices` | Devices screen, with sample devices for now |
| `feature/settings` | Settings screen |
| `feature/transfer` | Connect, send and receive screens |
| `core/designsystem` | Theme and shared UI components |
| `core/domain` | Models and interfaces, with no platform code |
| `core/protocol` | Message format and limits, with no sockets |
| `core/network` | Secure connections between devices |

See [docs/PLAN.md](docs/PLAN.md) for the roadmap.
