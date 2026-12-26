# JSOS V2 Beta 3

You can now follow a reply on your glasses, steer it from your phone and come back to the same conversation. [Download the signed apps](https://github.com/IWhatsskill/JSOS/releases/tag/v3.0.0-beta.3).

## Chat

You can start typing the moment you think of a follow-up. Use **Steer reply** to correct the request in progress or the send arrow to save a separate question for the next turn. **Stop reply** and `/stop` now target the current reply when Core can identify it.

Core checks pending questions when you reconnect. An old stop command should disappear from the queue, and earlier messages should keep their place when you load recent history. Longer answers stream to the glasses in sections. If the gateway supplies a shortened preview, Core can request the complete text.

If you send a message from another device, Core can pick it up in the open conversation before the agent replies. Core checks again when you return to the chat and retries temporary connection problems. A **New messages** button takes you to the latest reply without moving you while you read.

Tap an image in a reply to see it full size. Expand **Tool activity** to check the work behind the answer, including failed, blocked or skipped steps. Core hides standalone local image directives from the displayed and spoken reply. The gateway retains the original conversation.

## Glasses

Use the moon in Core or the **Do not disturb** setting on the HUD to pause interruptions. You can set a timer or turn alerts back on yourself. When alerts are enabled, a reply can take the glasses back to its conversation. An open draft or an approval can keep your place instead.

When the rest of the HUD goes idle during a route, the next turn can stay in view. You can also hide and restore the HUD by voice. The ring waits longer between unsuccessful reconnect attempts.

Open **Work history** in the regular chat tools to browse recent steps. **Chat & notifications → Tool activity** controls how much you see. Image previews work in both Rokid Chat and Open view.

When you hide the display with the ring, the first swipe opens the controls. Tap **Show HUD** to return. **Keep listening** pauses for questions and can recover from a brief interruption in the same conversation. If an approval is too long to show safely on the glasses, Core shows the full request for review.

## Updating

| App | Version code |
| --- | ---: |
| Core | 3000148 |
| HUD | 3000124 |
| Watch | 3000066 |

Keep your existing settings by installing the signed updates over the previous beta. Core and HUD exchange new messages for quiet hours and chat selection, so update them together. The watch uses the same phone connection as before.

[Installation and controls](GETTING_STARTED.md) · [Screenshots](SHOWCASE.md)

## What to check after updating

The automated checks use sample conversations. After installing, open an existing chat from Beta 2. Check that the earlier messages are still there. Send a new message from a second device and watch for it on the phone. Try the ring controls and a short walking route before relying on them. If a reply stops unexpectedly when you tap **Steer reply**, include the app version and the order of your taps in your report. Leave out personal conversations and connection details.
