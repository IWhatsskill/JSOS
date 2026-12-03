# Rokid integration notes (JSOS-V2)

How JSOS-V2 uses the Rokid glasses platform. Not Rokid documentation; for SDK terms and APIs use
Rokid's own developer resources. The 2.x notes this derives from are in the JSOS 2.x public tree.

## Dependencies

| Module | Role | Artifact |
| --- | --- | --- |
| `transport/rokid` | Core side, direct link (BLE pairing, SN check, custom commands) | `com.rokid.cxr:client-m:1.2.1` |
| `transport/rokid` | Core side, Hi Rokid / CXR-L link | `com.rokid.cxr:client-l:1.0.1`, as a jar stripped at build time |
| `transport/rokid-hud` | HUD side, bridge to the CXR system service | `com.rokid.cxr:cxr-service-bridge:1.0` |

Versions are pinned once in `gradle/libs.versions.toml`. `client-m` stays on 1.2.1: 1.2.2 has an open
Wi-Fi Direct regression report for the Pixel / Rokid Glasses combination (JSOS 2.x decision,
2026-08-29); an update needs its own device proof. The vendor repository is limited to the
`com.rokid.cxr` group in `settings.gradle.kts`. `minSdk = 28` on every Android module is the SDK floor.

## The stripped client-l jar

`client-l:1.0.1` ships the bridge classes (`Caps`, `CXRServiceBridge`, `CXRSocketProtocol`,
`BuildConfig`) and five native libraries that `client-m:1.2.1` also ships; both AARs together fail
the build with duplicate classes. JSOS 2.x checked in a hand-made `client-l-1.0.1-jsos-stripped.aar`.
JSOS-V2 keeps no binary: the Gradle task `:transport:rokid:stripRokidClientL`
(`build-logic/src/main/kotlin/jsos/rokid/StripAarClassesTask.kt`) resolves the vendor AAR, takes its
`classes.jar`, drops the 13 duplicate entries and writes
`transport/rokid/build/rokid/client-l-1.0.1-jsos-stripped.jar` (60 entries), which the module
compiles against and the app packages. The native libraries come from `client-m` alone, so nothing
is lost. The jar carries the CXR-L link, the authorization helper, the media stream service AIDL
and its callbacks.

Lint's `Aligned16KB` check is disabled in the four modules that carry these natives: Rokid's
libraries are not 16 KB page aligned, the glasses (Android 12) and the Pixel run 4 KB pages, and
JSOS 2.x ships the same binaries. Revisit with a new SDK release.

## Runtime credentials

The direct link needs the Rokid developer access key and client secret at runtime: the SDK
registers the key as the Rokid account and runs an SN check after the Bluetooth socket is up
(`transport/rokid/SnVerification.kt`: AES/CBC/PKCS5Padding, key = client secret bytes, IV = its
first 16 bytes, plaintext = the glasses' serial number). The first attempt sends a 16-byte
placeholder; the SDK answers `SN_CHECK_FAILED` with the serial already loaded, JSOS reads it from
the SDK's `GlassInfo` field, builds the payload, stores it and connects again. Core keeps the
credentials encrypted (`RokidCredentialStore`, Keystore cipher) and never compiles them into the
APK; pairing identifiers (socket UUID, MAC, SN payload) live in app-private preferences and never
reach the log.

## Two carriers, one protocol

- **Direct (CXR-M):** Core owns the Bluetooth link. Frames go as one string in a `Caps` on the
  `terminal` custom command; the glasses answer on `command`. Reconnects use the saved socket UUID
  and MAC with 2.x timings (1 s, factor 1.5, cap 60 s; an attempt without a link within 10 s counts
  as failed; odd attempts take the full `initBluetooth` path, even ones `connectBluetooth`).
- **Hi Rokid (CXR-L):** Core binds the media stream service of the global Hi Rokid app with the
  token from its authorization screen, opens a `CUSTOMAPP` session for the installed JSOS HUD
  package (`com.jsos.glasses`, `.v2` for debug builds) and is ready when both the service and the
  glasses report connected. Frames travel as `["command", json]` on `terminal`. The vendor AI
  callback ends the Hi Rokid assistant on every AI key press; `CxrLinkAiEventGuard` swaps it for a
  passive one (ported from 2.x). A dropped Hi Rokid link waits for a new authorization.
- **HUD (CXR-S):** the glasses app subscribes to `terminal`, answers on `command`, calls the bridge
  only from the main thread, reports itself up right away (the system service keeps a link the
  bridge does not replay) and lets the hello handshake find the phone. Stopping never calls
  `disconnectCXRDevice`: only the phone can bring that link back.

Both sides run the same `core/protocol` link: hello handshake with protocol major check, envelopes
over 420 characters as base64 chunks of 280, acknowledgements for chunked messages, bounded
reassembly (2 048 pieces, 4 partial messages, 30 s).

## The display sleeps, and only one carrier can wake it

The glasses turn their micro-LED off on their own, and Android's power manager on the glasses
does not control it. `client-m` (direct) can: `setGlassBrightness(int)`, `setScreenOffTimeout(long)`,
`setPowerOffTimeout(int)`, `notifyGlassScreenOff()`, plus a screen status listener. `client-l`
(Hi Rokid) and its media stream service have none of these, so over Hi Rokid the phone cannot
light the display at all. JSOS-V2 therefore wakes from both ends: Core calls the carrier's
`GlassesDisplay.wakeDisplay()` before every document (direct only, at most every 5 s as in 2.x),
and the HUD app holds a short bright wake lock whenever it renders one.

That is enough for reading and not enough for talking: the glasses sleep after about half a
minute and someone who is speaking touches nothing, so the display went dark mid-call. Core marks
a running call in the document it already sends (`TopStrip` pulse `LIVE`, `LISTEN` while the
microphone is open) and the HUD keeps `FLAG_KEEP_SCREEN_ON` exactly while that pulse is set. No
new message type, no second channel. Measured on the glasses: awake through six checks over a
minute of call, asleep from the second check after it.

## Starting and installing the HUD from the phone

Hi Rokid can manage apps on the glasses: `appIsInstalled`, `appStart`, `appUploadAndInstall`,
`appUninstall`, `appStop` on the CXR-L client; the direct CXR-M link has none of this. Two details
cost time, so they are written down:

- **`appStart` takes an activity name, not a package.** The vendor code checks that the session is
  `CUSTOMAPP`, then opens the activity inside the package that session was configured with. Passing
  a package name is refused with a bare `onOpenAppResult(false)`.
- **`appUploadAndInstall` reads a file path**, so a document the wearer picked has to be copied
  into the app's own storage first; the upload runs over Wi-Fi and takes minutes.

JSOS-V2 uses the first to bring the HUD back when the glasses sit at their launcher (once per
link, six seconds after the carrier is up and nobody greets), and the second behind INSTALL HUD
APK in Settings.

## The camera

Both carriers can take a picture, and the call looks different on each:

- **Direct (CXR-M):** `takeGlassPhoto(width, height, quality, callback)` on the `client-m` API.
- **Hi Rokid (CXR-L):** `takePhoto(width, height, quality)` on the CXR-L client, with the result
  arriving on a separate image callback. **The callback has to be registered after
  `configCXRSession(CUSTOMAPP, package)`**: while the session is still `NONE` the client drops
  `setCXRImageCbk` without an error. JSOS 2.x found that the hard way; V2 registers in that order
  and says so in the code.

Both go through one interface (`GlassesCamera` in `transport/rokid/Carriers.kt`): 1280 x 720,
JPEG quality 75, one picture at a time, 20 s timeout. Core does not store the picture on the
glasses or on the phone - it goes straight into the conversation as a base64 attachment with a
fixed caption, and only the size in KiB is logged.

## The keys belong to the app that is in front

Inside the JSOS HUD the keys are JSOS's, outside they are Rokid's - the 2.x rule, ported and
proven again on the device:

- The temple key arrives in the **glasses app** as `KEYCODE_NOTIFICATION` (83), not on the phone.
  A short press stays Rokid's, a hold of 1.3 s counts as JSOS voice.
- While the hold runs, an ordered-broadcast receiver for `com.android.action.ACTION_AI_START`
  with priority 999 aborts the broadcast, so the Rokid assistant never starts. The phone-side AI
  callback stays passive (`CxrLinkAiEventGuard`).
- **Deviation from 2.x, found on the device:** `KEYCODE_BACK` must not cancel the hold. The
  glasses send BACK some 300 ms after the temple key, so with 2.x's cancel list every hold died
  before it completed. Only the navigation keys cancel.
- Two conditions, both visible in the log: the HUD has to be in front and the display awake.
  While the glasses sleep, no key reaches the app at all.
- The R08 ring speaks media key codes (`RingKeys`: 88, 87, 126, 127, 85, 79) with a 75 ms debounce
  and a 400 ms double-tap window. Gestures are mapped once in `core/protocol/Gestures.kt`: swipe
  scrolls, tap jumps to the newest entry, long press is voice, and a double tap opens the menu on
  the touchpad (protocol 3.1, as in 2.x; before it was the next session) but is the camera on the
  ring. Inside the menu and the session list Core reads the same gestures as moving and choosing.

## The ring outside JSOS

Ported from JSOS 2.x (`JsosRingAccessibilityService`, `R08BleController`, the R08 navigators and
the accessibility recovery) into `app/hud/.../ring/`, with the same values:

- **Bridge:** an accessibility service in its own process `:ring` (a restart of the HUD process
  never drops the ring). While the JSOS HUD is in front it lets every key through; the HUD reads
  the ring itself (`RingKeys`, 400 ms double tap). Outside JSOS it reads the ring with `RingTaps`
  (75 ms bounce, taps up to 650 ms apart, at most four): skip keys move, one tap opens, two taps
  go back, three and four taps run the actions Core chose (`RingTapAction`: Rokid AI, photo, AR
  picture, AR recording, none; defaults AI and photo).
- **Pairing:** `R08BleController` scans for a device named `R08…`, bonds it, and writes the
  touch-control packets over the custom GATT service (`6e40fff0-…`, write `6e400002-…`, opcode
  0x3B, sum byte) that put the ring into media-key mode; 25 s scan, 18 s GATT timeout,
  keep-alive every 18 s, reconnects after 3 / 5 / 8 / 12 s.
- **Navigation:** the Rokid launcher's app carousel moves by queued swipe gestures (bursts of at
  most three), other screens walk the focus through clickable nodes and scroll where it cannot
  move; the volume and brightness pages take swipes as steps, the camera page takes a tap as the
  shutter, the music page and the home screen toggle the phone's music over AVRCP.
- **Rokid's assistant:** when the temple key is held for JSOS, the HUD also asks the bridge to
  close Rokid's own assistant once, should it open anyway (2.x safety net next to the aborted
  `ACTION_AI_START`).
- **Switching it on:** the bridge is an accessibility service, so Android asks the user once. With
  a one-time `adb shell pm grant <hud package> android.permission.WRITE_SECURE_SETTINGS`, JSOS
  switches it on itself (at HUD start, boot, unlock, update, Bluetooth on) and keeps every other
  enabled service. Without the grant, RING SETUP on the glasses menu opens the accessibility
  settings. Scanning needs `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` (2.x never asked for them at
  runtime; install with `-g` or grant them if the log says they are missing), the brightness page
  needs the `WRITE_SETTINGS` app-op.
- **From Core:** `hud.command` kinds `ring.actions` (value `"<triple>,<quadruple>"`, also sent on
  every new link), `ring.reconnect`, `ring.forget`, `ring.setup`; the glasses menu pages three and
  four carry the boxes.

## Public safety

Docs, screenshots and logs never carry Rokid account values, device names, MAC addresses, serial
numbers, socket UUIDs, tokens or signing material. The transport logs state changes and counts only.

## External resources

- Rokid Maven repository: https://maven.rokid.com/repository/maven-public/
- `client-m` metadata: https://maven.rokid.com/repository/maven-public/com/rokid/cxr/client-m/maven-metadata.xml
- Open `client-m:1.2.2` Wi-Fi Direct regression: https://github.com/rokid/community/issues/18
- Rokid developer portal: https://ar.rokid.com
