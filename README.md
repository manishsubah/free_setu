# Free Setu

Send files directly between Android phones and Windows or Mac laptops on the same Wi-Fi. No cloud, no account.

Built with Kotlin Multiplatform and Compose Multiplatform. **Early development:** pair a phone with a laptop once by scanning a QR code or comparing a 6-digit code, then tap the laptop to send files. The phone finds the laptop on the Wi-Fi by itself. Sending from the laptop comes later.

## Run

Android: open the project in Android Studio, then run `androidApp`.

Desktop:

```bash
./gradlew :app:desktopApp:run
```

## Test

```bash
./gradlew :core:designsystem:jvmTest :core:domain:jvmTest :core:protocol:jvmTest :core:storage:jvmTest :core:network:jvmTest :feature:devices:jvmTest :feature:pairing:jvmTest :feature:settings:jvmTest :feature:transfer:jvmTest :feature:transfer:testAndroidHostTest :app:shared:jvmTest :app:shared:testAndroidHostTest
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
| `feature/devices` | Devices screen: the paired devices |
| `feature/pairing` | Pair with a QR code or a matching code |
| `feature/settings` | Settings screen |
| `feature/transfer` | Send and receive screens |
| `core/designsystem` | Theme, shared UI components and the network permission request |
| `core/domain` | Models and interfaces, with no platform code |
| `core/protocol` | Message format and limits, with no sockets |
| `core/network` | Secure connections between devices |
| `core/storage` | Files and the database of paired devices |

See [docs/PLAN.md](docs/PLAN.md) for the roadmap.
