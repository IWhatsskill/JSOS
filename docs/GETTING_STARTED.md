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

## While an answer is coming in

Your gateway needs to support steering and queued input.

- Type a correction and choose **Steer reply** to send it into the current turn. For example, “Make that Saturday morning.”
- Tap the send arrow to ask a separate question after the current reply. **Queued** means the question is waiting. **Unconfirmed** means Core still needs a result from the gateway. Check the conversation before sending it again.
- Use the square **Stop reply** button or type `/stop` on its own to interrupt the current reply. A separate queued question can still receive an answer.

**In the source since Beta 3** · If the first words arrive before your gateway confirms the send, your question stays above the answer. You can steer the reply or queue another question while the text keeps coming in.

After reconnecting, Core checks the conversation for outstanding questions. If you scroll back, a question already in the chat should appear once, where you originally sent it.

Core checks the open chat again when you return to it. If your connection drops, it tries to catch up once you reconnect. While you’re reading older replies, tap **New messages** to go straight to the latest one. If a reply still seems to be missing, use **Refresh chat**. You don’t need to send your question again.

## Read earlier messages

This change is in the source after Beta 3. The Beta 3 downloads still use the earlier history view.

In an OpenClaw chat, scroll up in Core. When you reach the oldest message on screen, Core asks your gateway for the previous page. If the connection drops, tap the older messages control to retry. Tap **New messages** to return to the latest reply.

On your glasses, swipe back through the conversation with the ring. Keep going at the top to load earlier messages. Swipe forward to retrace your steps. The first message you can reach depends on what the gateway retained and whether it supports paging.

## Inspect a reply

Tap **Tool activity** above a reply to see its steps. If there are more than five, tap **Show all calls**. Choose a step for **Input** and **Output**. An empty result can mean that the gateway didn’t send the output. Core shows the elapsed time when the gateway supplied enough timing data. Overlapping tool calls count once toward the total interval.

On the glasses, open the chat tools and choose **Work history**. Swipe through the list and double-tap to return. Go to **Settings → Chat & notifications → Tool activity** to choose **Off**, **Icons only**, **Brief** or **Detailed**. Brief is the default. Detailed adds a call count to the activity indicator. Off hides the indicator and the work history shortcut. The original ring gestures stay the same.

If your agent attaches a picture, tap its preview on the phone to enlarge it. Tap the picture again or choose **Close**. The HUD shows a smaller green preview in Rokid Chat and Open view. Core accepts up to four supported images per reply, up to 6 MiB each. A link to an external site remains text. If an image fails to load, use **Retry** in Core when available.

## Take a break from alerts

In Core, tap the moon in Chat or open **Settings → HUD Link → Do not disturb**. On the glasses, open **Settings → Chat & notifications → Do not disturb**. The check mark shows the current choice. Swipe to move the outline and tap to confirm. Choose **30 minutes**, **1 hour**, **2 hours**, or **Until turned off**. Choose **Off** to resume.

Do not disturb controls JSOS interruptions on the glasses. It leaves the phone's Android notification settings alone. **Wake on stream** is a separate preference.

## Hide the HUD by voice

With Core connected and the normal HUD chat open, start dictation and say **“JSOS, dark mode on.”** Say **“JSOS, dark mode off”** to bring the chat back. The speech recognizer you selected stays available for this command while the display is hidden. With a cloud recognizer, audio may go to that provider and count toward usage.

To hide the display with the ring, tap and immediately swipe forward. While the HUD is dark, swipe once to bring up **Show HUD**. Tap to show your chat again, or swipe through the other choices. The menu closes after five seconds of inactivity. A small dot indicates when the microphone is recording.

**Keep listening** pauses when a question card needs an answer. If the glasses briefly lose their connection, the conversation can resume in the same chat within 30 seconds. When you switch chats, start listening again in the new one.

During dictation, **“Voice on”** and **“Voice off”** change whether replies are read aloud. **Voice only** in the chat tools shows the animated face. Dark mode hides the display.

If you're following a route, the next turn can stay visible when Home or the chat goes idle automatically. The first interaction wakes the rest of the HUD. Manually hiding the HUD also hides the route.

## Update from a previous V2 beta

Use matching, signed APKs from a single published release. Keep your apps installed. Update Core and HUD together, then update Watch if you use it. If Android refuses an update, check the installed package and signing certificate before going any further. Clearing app storage would remove your local settings.

After updating, open a recent conversation, scroll back, and reopen it. Check that the newest answer stays at the bottom. If you have an outstanding question, wait for the gateway to confirm its state.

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
