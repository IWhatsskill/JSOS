# JSOS V2 · Vibe on the go

[![V2 beta releases](https://img.shields.io/github/v/release/IWhatsskill/JSOS?include_prereleases&sort=semver&style=flat-square&label=V2%20beta)](https://github.com/IWhatsskill/JSOS/releases)
[![Android, Rokid and Wear OS](https://img.shields.io/badge/platforms-Android%2C%20Rokid%2C%20Wear%20OS-303936?style=flat-square)](#install)
[![AGPL-3.0 license](https://img.shields.io/github/license/IWhatsskill/JSOS?style=flat-square)](LICENSE)

JSOS brings your OpenClaw workspace to an Android phone, Rokid glasses, and a Wear OS watch. Start in Core, continue the same chat on the glasses, and answer an agent’s question or approval from the HUD.

![The same release review session in JSOS Core, HUD, and Watch](docs/images/v2-hero.webp)

[Download the V2 beta](https://github.com/IWhatsskill/JSOS/releases) · [Watch the cross-device demo](docs/videos/jsos-v2-demo.mp4) · [Explore the feature gallery](docs/SHOWCASE.md)

## Install

Open [GitHub Releases](https://github.com/IWhatsskill/JSOS/releases) and choose the **JSOS V2 Beta** pre-release. Download Core first. Add HUD and Watch for the devices you use, taking each APK and its SHA-256 checksum from the same release.

| App | Where it runs | What you use it for |
| --- | --- | --- |
| `JSOS-Core-V2.apk` | Android phone | Connect your gateway, switch agents and sessions, and manage paired devices. |
| `JSOS-HUD-V2.apk` | Compatible Rokid glasses | Read and dictate messages, navigate with the ring, and respond to agent prompts. |
| `JSOS-Watch-V2.apk` | Paired Wear OS watch | Read the Core session, hear its reply, and dictate when the watch and session support it. |

[Install, pair, or update your devices](docs/GETTING_STARTED.md) · [Stable JSOS 2.x](https://github.com/IWhatsskill/JSOS/releases/latest)

## Quick start

1. In Core, choose **Set up gateway**, enter your reachable OpenClaw gateway address and credentials, then select **Save & connect**. If the gateway requests device approval, approve JSOS there and reconnect.
2. Open **Chat**, select a session, and send a short message. Your first text reply confirms the gateway connection. Cloud speech uses the credentials for the speech provider you enable.
3. Pair compatible glasses in Hi Rokid. In Core, open **Deck → HUD Link** and authorize the connection. For Wear OS, pair the watch with the phone and open the JSOS watch app while Core is connected.
4. Open the chat on the HUD or watch. Look for the same session and latest reply you just saw in Core.

<table>
<tr>
<td><img src="docs/images/v2-core.webp" alt="JSOS Core with the Release review conversation" width="270"></td>
<td><img src="docs/images/v2-hud.webp" alt="The same conversation in the framed JSOS HUD" width="280"></td>
<td><img src="docs/images/v2-watch.webp" alt="The Release review session on JSOS Watch" width="230"></td>
</tr>
</table>

The screenshots and walkthrough use native Android UI renders with example data.

Choose a color theme in **Core → Settings → Appearance → Color theme**. The gallery compares all four themes on the same chat and shows the layout and position choices on the monochrome glasses HUD. [Compare Core themes and HUD views](docs/SHOWCASE.md#compare-core-color-themes)

## Work with OpenClaw, Codex, and Claude

Choose **New chat** in Core to start a separate conversation for the current agent. Select the previous session to return to its history.

In Core, open the chat actions and choose **Switch agent**. Select a connected agent and open its session. The composer’s model picker groups the models your gateway exposes by provider. You can change the model and reasoning level where that route offers those controls.

The example gateway in the screenshot exposes OpenClaw, Codex, and Claude profiles. Your gateway determines which agents, models, tools, and approval choices you see.

![The Core agent picker and provider-grouped model picker](docs/images/v2-agents.webp)

On the glasses, open **Sessions** from the HUD launcher. Swipe to a conversation and tap with the ring to open it. Choose **+ New** to start another chat for the current agent.

<img src="docs/images/v2-hud-agent-sessions.webp" alt="JSOS HUD session picker with + New and example OpenClaw, Codex, and Claude conversations. Codex is focused." width="480">

The HUD header shows which agent is active. The model and reasoning level appear when the gateway supplies them. The examples below use the same framed HUD layout.

![OpenClaw, Codex, and Claude example conversations shown in the JSOS HUD](docs/images/v2-hud-agent-chats.webp)

## Use the HUD without pulling out your phone

| To do this | On the glasses |
| --- | --- |
| Follow the chat | Swipe the ring to browse replies. Choose the framed view for a visible chat panel or Clear View for the transcript without the outline. |
| Ask another question | Use the chat’s microphone action to dictate. For several turns, open the chat tools and choose **Keep listening**. Select **Stop** in the same menu when you finish. |
| Set reading size and height | Open **Settings → Display**. Text size and vertical HUD position have separate controls. |
| Change what you see or hear | **Chat & notifications** controls your own messages and the send mode. **Voice & audio** controls read-aloud, voice provider, and where the sound plays. |

The small companion indicates listening, thinking, and speaking. During read-aloud its speaking face follows the playback level and settles in short pauses.

Choose **Voice only** in the HUD chat tools for a larger animated companion. Swipe to the chat tools and choose **Show chat panel** to see the transcript again. The active session, microphone, and playback continue across the switch.

![HUD settings overview with Display, Chat & notifications, and Voice & audio](docs/images/v2-hud-settings.webp)

## Answer the agent from the glasses

**Ask User.** When the gateway needs a choice, open the question in the HUD. Swipe to the option you want and tap to confirm. Some questions also accept a dictated answer.

**Approvals.** When the gateway requests permission for an action, read the action on the card. Choose the available response, such as **Allow once** or **Deny**. The gateway applies the decision.

<table>
<tr>
<td><img src="docs/images/v2-ask-user.webp" alt="Ask User with a focused answer option in the HUD" width="420"></td>
<td><img src="docs/images/v2-approval.webp" alt="An action and its approval choices in the HUD" width="420"></td>
</tr>
</table>

[See the full HUD workflow](docs/SHOWCASE.md#read-and-act-on-the-glasses)

## Use JSOS alongside Hi Rokid

Keep Hi Rokid installed and paired for Rokid’s native features. JSOS can use the Hi Rokid connection for HUD setup and operation. Leave the JSOS HUD to open a native feature, then reopen JSOS to continue the selected gateway chat. The active app controls what you see on the glasses. [Switch between Hi Rokid and JSOS](docs/GETTING_STARTED.md#switch-between-hi-rokid-and-jsos)

## How the devices share a session

~~~mermaid
flowchart LR
    Gateway[OpenClaw gateway] <--> Core[JSOS Core on Android]
    Core <--> HUD[JSOS HUD on Rokid glasses]
    Core <--> Watch[JSOS Watch on Wear OS]
    Ring[Ring] --> HUD
~~~

The gateway keeps the chat history and runs the agent’s tools. Core holds the gateway connection and forwards the selected session and supported actions to the HUD and watch. The ring controls the HUD. Rokid pairing, wake behavior, and app installation depend on the connection mode. [Rokid integration notes](docs/ROKID.md)

## Build and contribute

The Android projects use JDK 21 and Android SDK 37. The [build instructions](docs/GETTING_STARTED.md#build-from-source) cover Core, HUD, and Watch. For a useful [issue report](https://github.com/IWhatsskill/JSOS/issues), include your JSOS version, device, and a short sequence that reproduces the behavior.

JSOS is distributed under [AGPL-3.0](LICENSE). See [COPYRIGHT](COPYRIGHT) for attribution and third-party notices.
