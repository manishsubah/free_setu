# Free Setu

Send files directly between Android phones, iPhones, and Windows or Mac laptops on the same Wi-Fi. No cloud, no account.

Built with Kotlin Multiplatform and Compose Multiplatform. Pair devices by scanning a QR code or comparing a six-digit code. Paired devices find each other on the local network.

## What you can do

- Send multiple files in either direction. Choose files in the app, use Android Share, or drag files into the desktop window. Review the recipient, files, and total size before pressing **Send files**.
- Accept or decline incoming files. See transfer speed and progress, cancel if needed, and resume an interrupted transfer when both devices are available again.
- Continue an active Android transfer from the background. Open the app to accept new transfers.
- View sent and received files in History, edit your device name, and choose where desktop downloads are saved.

On iOS, keep Free Setu open during transfers. Allow local network access, pair by comparing the six-digit code, and choose files with the system picker. Find received files in the Free Setu download folder under the app in **Files → On My iPhone**.

## Privacy

- Files go directly to a device you paired, over TLS 1.3. The app has no server, account, ads or usage statistics.
- The app connects only to private addresses on your local network. Wi-Fi networks that give devices public addresses, as some universities do, do not work.
- Android asks for the camera only when you scan a QR code. Pictures stay in memory and are never saved. You can pair with the six-digit code instead.
- On iPhone, received files and the app's database stay out of iPhone and iCloud backups. Copy files you want to keep to another folder, because files left in the app are lost with the phone.
- On Mac and Windows, received files are marked as downloaded, so the system may ask before opening an app or a script.

Someone on the same Wi-Fi can recognize a device by its public key, but cannot read or exchange files with it. [docs/PLAN.md](docs/PLAN.md) explains why.

## Run

Android: open the project in Android Studio, then run `androidApp`.

iOS: open `app/iosApp/iosApp.xcodeproj` in Xcode and run the `iosApp` scheme on an iPhone simulator.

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
