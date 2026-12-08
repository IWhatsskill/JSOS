# Set up JSOS V2 on your devices

Download the Core, HUD, and optional Watch APKs for the same version from [GitHub Releases](https://github.com/IWhatsskill/JSOS/releases). Verify their published SHA-256 checksums before installing. The release page lists its tested package versions.

## Set up a new installation

1. Install Core on your Android phone, the HUD app on your Rokid glasses, and the optional Watch app on your Wear OS watch. You can use Hi Rokid on your phone to install the HUD app. Pair your watch with your phone. The Core and Watch apps must use the same build variant and signing certificate.
2. Open Core and choose **Set up gateway**. Enter the address and credentials for an OpenClaw gateway your phone can reach. If you enter a complete TLS address such as `wss://gateway.example.org`, Core keeps the supplied scheme. Choose **SAVE & CONNECT**. If your gateway asks you to approve the device, approve JSOS in your gateway's administration interface and reconnect.
3. Open Chat, select a session of your own for testing, and send a short message. Wait for the first reply. Chat works without speech provider keys. Enter your own provider keys if you want to use cloud speech features.
4. On the Deck, open **HUD Link** and authorize the connection to the glasses you already paired in Hi Rokid. Direct Rokid mode requires the appropriate developer credentials. If you use a watch, open its companion app and check that Core is online and the watch shows the same session as the phone.

## Switch between Hi Rokid and JSOS

1. Keep the glasses paired in **Hi Rokid**. If using the Hi Rokid connection in Core, grant authorization from **Deck → HUD Link** when prompted.
2. To use a native Rokid feature, leave or close the JSOS HUD and open the feature from the glasses or the Hi Rokid app as usual. For example, native navigation comes to the foreground when you start a route in Hi Rokid.
3. To return to the JSOS conversation, reopen JSOS HUD on the glasses or use **Start HUD** in Core. Open the chat to continue the selected gateway session.

If the Hi Rokid connection needs authorization again, reopen **HUD Link** in Core and repeat authorization. Native Rokid features and the JSOS HUD take turns in the foreground. [How the Hi Rokid connection works](ROKID.md)

## Check a HUD question or approval

Ask your gateway agent a question from Core and open the same session in the HUD. If a supported **Ask User** card appears, choose one of the answers with the ring. Review the action shown on an **Approval** card before confirming. The available choices depend on your gateway.

To keep the normal HUD chat listening between turns, open the chat tools and choose **Keep listening**. Select **Stop** in that menu when finished. Enable read-aloud in the HUD audio settings to hear replies.

## Update from public JSOS 2.x

For an in-place update, Android requires the same package name and a compatible signing key. Keep the existing app installed and check that Android accepts the new package as an update. Uninstalling the app or clearing its storage removes your local setup.

When you update the public phone app (`com.jsos.phone`), Core reads supported V1 settings from the same device. It fills only settings groups that are still empty. These can include the saved gateway address, port and token, Rokid developer credentials, supported speech provider keys, your selected voice and provider, and speech rate. Core re-encrypts secrets within the app and preserves the original V1 values. Speech output routes that V2 no longer supports start disabled.

Your gateway stores chats and server-side sessions. Once Core reconnects, you can select those sessions again. You may need to approve Core's V2 device identity on the gateway and reauthorize the glasses connection in Hi Rokid. The import excludes ring settings, local drafts, history on the old watch, and private extensions. The old Watch app has a different Android package name. In V2, the Watch app uses the same package name as Core on the phone.

The development variants with the `.v2` and `.v2test` suffixes have separate app storage. To move from the V2 test package to the regular V2 development package, use the built-in transfer and confirm it when prompted.

## Build from source

Use Android SDK 37 and JDK 21. Run the following command from the repository root to build development APKs for all three base apps.

```sh
./gradlew :app:phone:assembleDebug :app:hud:assembleDebug :app:watch:assembleDebug
```

A publicly distributed update requires the release package names and the original publisher's signing key under the publisher's control. Keep signing material outside the source tree. Retain the notices in `COPYRIGHT` and the font licenses under `design/fonts/`.

### Prepare a public source copy

Run the export command from a Git checkout containing the tracked files intended for publication.

```sh
python3 tools/public-source.py ../jsos-public-source
```

The destination must be a new directory outside the checkout. The exporter omits Git history, private extensions, device logs, local build files, and signing material. To check a candidate before committing it, add `--include-untracked` to include eligible new source files that Git does not ignore. The script prints a checksum identifying the exported contents.

To build the copy, make the Android SDK available and run the Gradle tasks above from the new directory. Before distribution, verify the committed source, the license notices, the rights to publish the included media, and the publisher's signature.
