# Security hardening: files go only between two paired devices

A security review found four places where data could leave the two devices, or where the system was not warned about a received file. This note explains the fixes. The pairing and transfer messages did not change.

| Gap | Fix |
|---|---|
| Google's QR scanner reported usage statistics to Google | Our own scanner, which works offline |
| A QR code or typed address could point to a server on the internet | Only local addresses are allowed, in both directions |
| Received files could be copied to iCloud in an iPhone backup | The app's folders stay out of backups |
| Mac and Windows did not know that a file came from another device | Received files are marked as downloaded |

## Read in this order

1. `core/domain/.../PeerAddress.kt` has the one rule for local addresses: `isPrivate` and `staysLocal`.
2. `core/network/.../tls/TlsPeerConnector.kt` applies it before a connection opens. Scanned, typed, discovered and saved addresses all pass through here.
3. `core/network/.../tls/TlsServer.kt` and `TlsTransport.ios.kt` apply it to incoming connections, before the TLS handshake.
4. `core/domain/.../PairingInvitation.kt` and `ChooseDeviceViewModel.kt` refuse a public address early, so the user sees a clear message.
5. `app/shared/src/androidMain/.../scan/`: `CameraCodeScanner` opens `ScanActivity`, which shows `ScannerContent` and gives each picture to `QrReader`.
6. `core/storage/src/iosMain/.../IosFiles.kt` keeps the app's folders out of backups.
7. `core/storage/src/jvmMain/.../DownloadMark.kt` writes the mark. `FolderSink.kt` uses it before a file gets its final name.

## Terms

- **Private address:** an address that only works inside a home or office network: `10.x`, `172.16.x` to `172.31.x`, and `192.168.x`. Internet routers do not forward them.
- **Loopback:** `127.x`, the device itself. Traffic to it never reaches the network.
- **Exported activity:** an Android screen that other apps can open. `ScanActivity` is not exported.
- **Brightness plane:** the black-and-white part of a camera picture. A QR code needs no color, so the reader uses only this part.
- **Quarantine:** the mark that macOS puts on downloads. Gatekeeper checks it before opening an app.
- **Zone.Identifier:** the same idea on Windows. It is stored in a hidden second part of the file, called an alternate data stream.

## How it works on each system

- **Android:** the camera question appears only after pressing Scan. If the user refuses, a message explains how to allow it, and the matching code still works. The app still has the internet permission, because Android requires it for local connections too.
- **Desktop:** Java writes Mac attributes with `user.` before the name, which macOS does not recognize. So the app runs Apple's `/usr/bin/xattr`. On Windows, Java can write the mark itself. Linux has no common mark, so nothing is written.
- **iPhone:** the backup setting is applied at every start, so older installs are covered. Mobile data is forbidden for connections. The iPhone app has no scanner and pairs with the matching code.

## Choices

| Chosen | Rejected | Why |
|---|---|---|
| CameraX and ZXing | Google's scanner | It needs no camera permission, but it sends statistics to Google. |
| CameraX and ZXing | Matching code only | Scanning is faster, and the owner wanted to keep it. |
| Check the address at the connection | Check only on the screens | A saved or discovered address never passes a screen. |
| Private IPv4 only | Any address on the same subnet | The rule is simple and easy to test. The cost: networks with public addresses do not work. |
| Mark the partial file | Mark the finished file | The final file would exist for a moment without a mark. |
| Save the file when marking fails | Refuse the file | Some USB drives do not support marks, and the user already accepted the file. |
| Document device tracking | Fix it now | It needs a new connection design. See [PLAN.md](../PLAN.md). |

An address check does not prove who a device is. A VPN can also use private addresses. The saved key is what decides who may exchange files; the address check is a second layer.

## A test that failed sometimes

`FileTransferTest.aFileArrivesUnchanged` failed once and then passed. The test closed the receiver as soon as the *sender* was finished. Sometimes the receiver had not yet deleted its record of the unfinished transfer. A temporary delay of 50 ms made the old test fail every time, which proved the cause. The tests now wait until the receiver is finished too. The app itself was not wrong.

## Checked

- Attack tests: a public address in a QR code, typed and saved; an incoming public address; lookalikes such as `172.32.0.1` and `192.169.0.1`; and damaged QR codes.
- The Android release app contains no Play services, ML Kit, Firebase or preview screens.
- On an Android 17 emulator: refused the camera, then allowed it, scanned a real pairing code, paired, and sent a 67 MB file. The other side was a temporary program on the Mac that ran the app's real pairing and receiving code, not the app's window. The file arrived unchanged and had the Mac's download mark.
- On an iPhone simulator: the app started, opened its receiver, and both folders were excluded from backup.

## Still to check on real devices

- [ ] **Android phone:** scan a code from a laptop screen, in good and in poor light.
- [ ] **Windows:** receive an `.exe` or `.bat` file. Open Properties and look for the security note, then check that Windows warns before opening it.
- [ ] **Mac:** receive an app in the Free Setu window, and check that macOS asks before opening it.
- [ ] **iPhone:** pair and transfer in both directions. Then make a backup, restore it to a test device, and check that the received files are not there.

## Interview questions

1. **Why check the address if TLS already checks the key?** Without the check, a bad QR code could make the app contact a server on the internet. TLS would refuse it later, but the server would already know the user's address.
2. **Why put the check in the connector and not in the view model?** Every connection passes through the connector. A view model covers only its own screen.
3. **Why does an app without internet features need Android's internet permission?** Android requires it for every network socket, also on the local network. So the permission alone does not show where data goes.
4. **How do you find data that a library sends?** Look at the dependency tree, the merged manifest and the final app file, not only at your own code.
5. **How do you prove the cause of a test that fails sometimes?** Make the suspected timing worse. If the test then always fails, and the fixed test still passes, the cause is confirmed.

## Exercise

Some networks give devices link-local addresses, `169.254.x`, when there is no router. Decide whether `staysLocal` should allow them. Write the tests first, including lookalikes such as `169.253.0.1`, and then change the rule.
