# Free Setu

Send files directly between Android phones and Windows or Mac laptops on the same Wi-Fi. No cloud, no account.

Built with Kotlin Multiplatform and Compose Multiplatform. **Early development: file sharing is not available yet.**

## Run

Android: open the project in Android Studio, then run `androidApp`.

Desktop:

```bash
./gradlew :app:desktopApp:run
```

## Test

```bash
./gradlew :core:domain:jvmTest :core:storage:jvmTest :core:network:jvmTest :app:shared:jvmTest :app:shared:testAndroidHostTest
```

With an Android emulator running:

```bash
./gradlew :core:network:connectedAndroidDeviceTest
```

## Modules

| Module | Job |
|---|---|
| `app/androidApp`, `app/desktopApp`, `app/iosApp` | Small launcher for each platform |
| `app/shared` | Shared UI |
| `core/domain` | Models and interfaces, with no platform code |
| `core/network` | Secure connections between devices |

See [docs/PLAN.md](docs/PLAN.md) for the roadmap.
