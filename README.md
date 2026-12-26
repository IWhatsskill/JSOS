# JSOS V2 · Vibe on the go

[![V2 beta releases](https://img.shields.io/github/v/release/IWhatsskill/JSOS?include_prereleases&sort=semver&style=flat-square&label=V2%20beta)](https://github.com/IWhatsskill/JSOS/releases)
[![Android, Rokid and Wear OS](https://img.shields.io/badge/platforms-Android%2C%20Rokid%2C%20Wear%20OS-303936?style=flat-square)](#install)
[![AGPL-3.0 license](https://img.shields.io/github/license/IWhatsskill/JSOS?style=flat-square)](LICENSE)

![JSOS V2 on Rokid glasses with an Ask User card ready for ring input](docs/images/v2-hero-ask-user.png)

Start a chat in Core before you head out. If your agent needs an answer or approval, read the request on your Rokid glasses and respond with the ring. You can catch up on the same OpenClaw conversation later on your Wear OS watch.

[Download the V2 beta](https://github.com/IWhatsskill/JSOS/releases) · [Watch the cross-device demo](docs/videos/jsos-v2-demo.mp4) · [Explore the feature gallery](docs/SHOWCASE.md)

## Install

Find the **JSOS V2 Beta** pre-release on [GitHub Releases](https://github.com/IWhatsskill/JSOS/releases). Start with Core on your phone, then add the apps for your glasses and watch. Use the APKs and SHA-256 checksums from the same release.

| App | Where it runs |
| --- | --- |
| `JSOS-Core-V2.apk` | Android phone |
| `JSOS-HUD-V2.apk` | Compatible Rokid glasses |
| `JSOS-Watch-V2.apk` | Paired Wear OS watch |

[Install, pair, or update your devices](docs/GETTING_STARTED.md) · [Stable JSOS 2.x](https://github.com/IWhatsskill/JSOS/releases/latest)

## Quick start

1. In Core, tap **Set up gateway**, enter an OpenClaw address your phone can reach and your credentials, then tap **Save & connect**. If OpenClaw asks you to approve the device, approve JSOS there and reconnect.
2. Pick a session in **Chat** and send a short message. Once you get a reply, you know the connection works. If you use cloud speech, add credentials for the provider you choose.
3. Pair your glasses in Hi Rokid, then authorize them from **Deck → HUD Link** in Core. For Wear OS, pair the watch with your phone and open the JSOS watch app while Core is connected.
4. Open the chat on your glasses or watch and look for the reply you just got. On the watch, you can also hear replies or dictate when your device and session support it.

<table>
<tr>
<td><img src="docs/images/v2-core.webp" alt="JSOS Core with the Release review conversation" width="270"></td>
<td><img src="docs/images/v2-hud.webp" alt="The same conversation in the framed JSOS HUD" width="280"></td>
<td><img src="docs/images/v2-watch.webp" alt="The Release review session on JSOS Watch" width="230"></td>
</tr>
</table>

The screenshots and video show the Android apps with sample conversations.

Pick your phone’s colors under **Core → Settings → Appearance → Color theme**. The Rokid HUD uses a monochrome display. [Compare Core themes and HUD views](docs/SHOWCASE.md#compare-core-color-themes)

## While your agent is working

You ask for a walking route. Halfway through the answer you remember you need to be back by noon. Type that in Core and tap **Steer reply** to add it to the request already in progress. If you also want to know when the train leaves, send that as a follow-up. It waits its turn.

<table>
<tr>
<td align="center" width="48%"><img src="design/phone/src/test/roborazzi/com.jsos.design.phone.screens.ChatScreenScreenshotTest.steerDuringReply.png" alt="Core with a reply in progress, a queued question about a train and a new time constraint ready to send" width="285"></td>
<td align="center" width="52%"><img src="design/hud/src/test/roborazzi/com.jsos.design.hud.render.HudDocumentRendererTest.rendersQuietHours.png" alt="Rokid HUD showing the Do not disturb durations with one hour in focus" width="380"></td>
</tr>
<tr>
<td align="center">Steer the current reply or queue your next question.</td>
<td align="center">Choose how long the glasses should stay quiet.</td>
</tr>
</table>

Tap the moon in Core or open **Settings → Chat & notifications → Do not disturb** on the glasses. Pick a duration or leave it on until you turn it off. You can still open the conversation yourself.

If you’re reading an older message when the answer comes in, Core keeps your place. Tap **New messages** to jump to the end. When you return to the chat after locking your phone, Core checks the conversation again.

### See the work behind a reply

Ask your agent for a chart. On the train, you can glance at the preview on your glasses. When you have your phone out, tap the chart in Core to see it full size. If a number looks off, expand **Tool activity** above the answer. Select a step to check the input and output your gateway shared.

<table>
<tr>
<td align="center" width="46%"><img src="docs/images/v2-tool-activity.png" alt="Core showing a chart of weekday rides with the command and its output expanded" width="292"></td>
<td align="center"><img src="docs/images/v2-image-reply.png" alt="The same weekly chart and one-sentence answer in the framed monochrome HUD" width="420"></td>
</tr>
</table>

On the glasses, open **Work history** at the end of the chat tools. You’ll see what ran and how it went. Command lines and file paths stay on the phone. Choose how much appears during a reply under **Settings → Chat & notifications → Tool activity**.

[Beta 3 notes](docs/BETA_3.md) · [Try the chat controls](docs/GETTING_STARTED.md#while-an-answer-is-coming-in) · [Compare the two HUD views](docs/SHOWCASE.md#read-a-chart-on-the-go)

## Work with OpenClaw, Codex, and Claude

![JSOS V2 on Rokid glasses with OpenClaw, Codex, and Claude logos and a demo session picker](docs/images/v2-agent-session-banner.png)

Open **Sessions** on the glasses, swipe to the chat you want, and tap the ring to pick up where you left off. To see which OpenClaw, Codex, and Claude profiles are available on your gateway, open the chat menu in Core and choose **Switch agent**. If you start a fresh chat, you can still return to the previous one and its history.

The composer groups models by provider and shows a reasoning control when the route supports it.

![The Core agent picker and provider-grouped model picker](docs/images/v2-agents.webp)

To start a new conversation with the current agent, choose **New chat** in Core or **+ New** on the HUD.

<img src="docs/images/v2-hud-agent-sessions.webp" alt="JSOS HUD session picker with + New and example OpenClaw, Codex, and Claude conversations. Codex is focused." width="480">

The name at the top tells you who you’re talking to. The model and reasoning level appear there when your gateway provides them.

![OpenClaw, Codex, and Claude example conversations shown in the JSOS HUD](docs/images/v2-hud-agent-chats.webp)

## Use the HUD without pulling out your phone

Swipe the ring to browse replies. Use the microphone to ask a follow-up. If you’re going back and forth, choose **Keep listening** in the chat tools so you can ask your next question. **Stop** is in the same menu.

The little face shows when the agent is listening, thinking, or speaking. Its bars follow the audio and settle in the pauses. Choose **Voice only** in the Rokid or Arc chat tools for a larger animated face. Tap **Show chat panel** to read again. You can switch while the microphone or playback is running.

Use the framed chat for a visible panel or **Open view** for text without the outline. **Settings → Display** has separate controls for text size and position. Use **Chat & notifications** for your messages and send mode, and **Voice & audio** for read-aloud, the voice provider, and where the sound plays.

![HUD settings overview with Display, Chat & notifications, and Voice & audio](docs/images/v2-hud-settings.webp)

## Answer the agent from the glasses

Sometimes your agent needs an answer before it can carry on. Open the **Ask User** card on the glasses, swipe to your choice, and tap the ring. Some questions also let you dictate an answer.

If the agent needs permission to run an action, the **Approval** card shows what it wants to do. Read it and choose a response. Your gateway supplies the options, such as **Allow once** or **Deny**, and applies your decision. If the HUD says **Shortened · review in Core**, read the full request on your phone before deciding.

<table>
<tr>
<td><img src="docs/images/v2-ask-user.webp" alt="Ask User with a focused answer option in the HUD" width="420"></td>
<td><img src="docs/images/v2-approval.webp" alt="An action and its approval choices in the HUD" width="420"></td>
</tr>
</table>

[See the full HUD workflow](docs/SHOWCASE.md#read-and-act-on-the-glasses)

## Use JSOS alongside Hi Rokid

Keep Hi Rokid paired for native features such as navigation. Leave the JSOS HUD to use them, then reopen JSOS to get back to your chat. The glasses show whichever app is in front. JSOS can also use the Hi Rokid link to set up and run the HUD. [Switch between Hi Rokid and JSOS](docs/GETTING_STARTED.md#switch-between-hi-rokid-and-jsos)

## How the devices share a session

~~~mermaid
flowchart LR
    Gateway[OpenClaw gateway] <--> Core[JSOS Core on Android]
    Core <--> HUD[JSOS HUD on Rokid glasses]
    Core <--> Watch[JSOS Watch on Wear OS]
    Ring[Ring] --> HUD
~~~

OpenClaw keeps the chat history and runs the agent’s tools. Core connects to your gateway and shares the selected session and supported actions with the glasses and watch. Pairing, wake, and app installation depend on the glasses’ connection mode. [Rokid integration notes](docs/ROKID.md)

## Build and contribute

You’ll need JDK 21 and Android SDK 37 to build Core, HUD, and Watch. Follow the [build instructions](docs/GETTING_STARTED.md#build-from-source). If you [report an issue](https://github.com/IWhatsskill/JSOS/issues), tell us your device, JSOS version, and what you did before the problem came up.

JSOS is distributed under [AGPL-3.0](LICENSE). See [COPYRIGHT](COPYRIGHT) for attribution and third-party notices.
