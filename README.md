![JSOS V2 on Rokid glasses. The Sessions menu shows OpenClaw, Codex and Claude.](docs/images/v2-agent-session-banner.png)

<h1 align="center">JSOS V2&thinsp;·&thinsp;Vibe&nbsp;on&nbsp;the&nbsp;go</h1>

<p align="center">
  <a href="https://github.com/IWhatsskill/JSOS/releases"><img alt="V2 beta releases" src="https://img.shields.io/github/v/release/IWhatsskill/JSOS?include_prereleases&amp;sort=semver&amp;style=flat-square&amp;label=V2%20beta"></a>
  <a href="LICENSE"><img alt="AGPL-3.0 license" src="https://img.shields.io/github/license/IWhatsskill/JSOS?style=flat-square"></a>
</p>

<p align="center">
  JSOS brings your OpenClaw chats to Rokid glasses and Wear OS.<br>
  Start in Core on Android, then answer with the ring or your voice.
</p>

<p align="center">
  <strong><a href="https://github.com/IWhatsskill/JSOS/releases/tag/v3.0.0-beta.3">Get Beta 3</a></strong> ·
  <a href="docs/videos/jsos-v2-demo.mp4">Demo</a> ·
  <a href="#install">Install</a> ·
  <a href="docs/SHOWCASE.md">Gallery</a>
</p>

## Work with OpenClaw, Codex, and Claude

The review you started at your desk comes back as you’re heading out. Open **Sessions** on your glasses, swipe to the review and tap the ring.

![OpenClaw checks a release, Codex reviews a change and Claude drafts an acceptance check in the HUD.](docs/images/v2-hud-agent-chats.webp)

In Core, open the chat menu and choose **Switch agent**. Your OpenClaw gateway determines which agents you can use. The composer groups models by provider and shows a reasoning control when available.

**New chat** in Core and **+ New** on the glasses start a separate conversation with the current agent. Your previous chat stays in **Sessions** with its history intact.

[HUD sessions](docs/images/v2-hud-agent-sessions.webp) · [Agents and models](docs/SHOWCASE.md#choose-a-workspace-agent)

## Read or listen on the glasses

![Rokid Chat shows the reply inside a frame. Open view leaves the text on its own. Voice only shows the animated face.](docs/images/v2-hud-views.webp)

**Rokid Chat** puts a frame around your conversation. **Open view** removes it. At the top you’ll see who’s replying, along with the model and reasoning level if your gateway provides them.

For a spoken conversation, choose **Voice only** in the Rokid or Arc chat tools. The face changes as your agent listens, thinks and speaks. The bars move with the audio. Tap **Show chat panel** to read along again, even while the agent is talking.

Swipe the ring to browse replies. To talk back and forth, choose **Keep listening** in the chat tools. Turn on read-aloud to hear replies. **Stop** in the same menu closes the microphone.

[Layouts and positions](docs/SHOWCASE.md#make-the-hud-yours) · [HUD settings](docs/images/v2-hud-settings.webp)

## Questions and approvals

Your agent asks which checks to run. Swipe to **Docs only** on the **Ask User** card and tap the ring. You can also dictate an answer when the card offers it.

<p align="center">
  <a href="docs/images/v2-ask-user.webp"><img src="docs/images/v2-ask-user.webp" alt="The Ask User card has Docs only selected." width="48%"></a>
  <a href="docs/images/v2-approval.webp"><img src="docs/images/v2-approval.webp" alt="The Approval card shows the documentation check and offers Allow once or Deny." width="48%"></a>
</p>

An **Approval** card shows the action your agent wants to take. Your gateway supplies the choices, such as **Allow once** or **Deny**. If the glasses say **Shortened · review in Core**, read the full request on your phone before deciding.

[Try a question or approval](docs/GETTING_STARTED.md#check-a-hud-question-or-approval)

## While your agent is working

While your agent is planning a walk, you remember you need to be back by noon. Type that in Core and tap **Steer reply** to change the current request. Want to ask about the train home, too? Use the send arrow to queue that question for the next turn. Both controls depend on your gateway.

Core keeps your place while you read older replies. Tap **New messages** to jump to the latest one. When you return to the chat or reconnect, Core checks for messages you missed.

**In the source since Beta 3** · Scroll up in Core or swipe back through the chat on your glasses to [read earlier messages](docs/GETTING_STARTED.md#read-earlier-messages). JSOS loads more as you go, as far back as your gateway keeps them.

For a quiet hour, tap the moon in Core or choose **Settings → Chat & notifications → Do not disturb** on the glasses. You can still open the conversation yourself.

[Controls](docs/SHOWCASE.md#change-a-plan-mid-reply) · [Steer a reply](docs/GETTING_STARTED.md#while-an-answer-is-coming-in) · [Beta 3 notes](docs/BETA_3.md)

### Check the work behind a reply

Ask your agent to chart this week’s rides. The preview on your glasses shows that Friday was busiest. Tap the chart in Core to enlarge it, or open **Tool activity** to see how the agent made it.

<p align="center">
  <a href="docs/images/v2-tool-activity.png"><img src="docs/images/v2-tool-activity.png" alt="Core shows two completed steps, one skipped step and a chart of weekday rides." width="34%"></a>
  <a href="docs/images/v2-image-reply.png"><img src="docs/images/v2-image-reply.png" alt="Rokid Chat shows the same chart with Friday highlighted." width="55%"></a>
</p>

Select a step in Core to inspect the input and output your gateway shared. On the glasses, open **Work history** in the chat tools. Command lines and file paths stay on the phone. Choose how much the HUD shows under **Settings → Chat & notifications → Tool activity**.

[Compare HUD views](docs/SHOWCASE.md#read-a-chart-on-the-go) · [Inspect a reply](docs/GETTING_STARTED.md#inspect-a-reply)

## Install

<a href="docs/GETTING_STARTED.md"><img alt="Android, Rokid and Wear OS" src="https://img.shields.io/badge/platforms-Android%2C%20Rokid%2C%20Wear%20OS-303936?style=flat-square"></a>

Download the [signed Beta 3 apps and checksums](https://github.com/IWhatsskill/JSOS/releases/tag/v3.0.0-beta.3). Start with Core on your phone. If you’re updating from Beta 2, leave the apps installed and update Core and HUD together.

| Download | Install on |
| --- | --- |
| [Core APK](https://github.com/IWhatsskill/JSOS/releases/download/v3.0.0-beta.3/JSOS-Core-V2.apk) | Android phone |
| [HUD APK](https://github.com/IWhatsskill/JSOS/releases/download/v3.0.0-beta.3/JSOS-HUD-V2.apk) | Compatible Rokid glasses |
| [Watch APK](https://github.com/IWhatsskill/JSOS/releases/download/v3.0.0-beta.3/JSOS-Watch-V2.apk) | Wear OS watch (optional) |

[SHA-256](https://github.com/IWhatsskill/JSOS/releases/download/v3.0.0-beta.3/SHA256SUMS.txt) · [Setup guide](docs/GETTING_STARTED.md) · [Stable 2.x](https://github.com/IWhatsskill/JSOS/releases/latest)

## Quick start

1. In Core, tap **Set up gateway**. Enter the address and credentials for an OpenClaw gateway your phone can reach. Tap **Save & connect**. If the gateway asks you to approve the device, approve JSOS there and reconnect.
2. Open **Chat**, pick a session and send a short message. Wait for the reply. You only need speech provider credentials if you use cloud speech.
3. Pair your glasses in Hi Rokid, then authorize them in Core under **Deck → HUD Link**. If you use a watch, pair it with the phone and open the JSOS watch app while Core is connected.
4. Open the same conversation on your glasses or watch and look for the reply. On a supported watch and session, you can also dictate and hear replies.

<p align="center">
  <a href="docs/images/v2-core.webp"><img src="docs/images/v2-core.webp" alt="A release review in Core on Android." width="24%"></a>
  <a href="docs/images/v2-hud.webp"><img src="docs/images/v2-hud.webp" alt="The release review on Rokid glasses." width="40%"></a>
  <a href="docs/images/v2-watch.webp"><img src="docs/images/v2-watch.webp" alt="The result on Wear OS with read-aloud and dictation controls." width="28%"></a>
</p>

The screenshots and video use sample conversations. Pick a phone theme under **Core → Settings → Appearance → Color theme**. The Rokid display is monochrome. [Compare Core themes](docs/SHOWCASE.md#compare-core-color-themes)

### Adjust the HUD

Open **Settings → Display** on the glasses for text size and position. **Chat & notifications** controls how your messages appear and how you send them. **Voice & audio** lets you choose the voice, read-aloud settings and playback device.

### Use JSOS alongside Hi Rokid

Keep Hi Rokid paired for native features such as navigation. Leave the JSOS HUD to use them, then reopen JSOS to return to your chat. The glasses show whichever app is in front. You can also use the Hi Rokid connection to set up and start the HUD from Core. [Switch between Hi Rokid and JSOS](docs/GETTING_STARTED.md#switch-between-hi-rokid-and-jsos)

## How the devices share a session

OpenClaw keeps the chat history and runs your agent’s tools. Core shares the selected session with the glasses and watch. The ring controls the HUD. Pairing, wake and app installation depend on the glasses’ connection mode.

```mermaid
flowchart LR
    Gateway[OpenClaw gateway] <--> Core[JSOS Core on Android]
    Core <--> HUD[JSOS HUD on Rokid glasses]
    Core <--> Watch[JSOS Watch on Wear OS]
    Ring[Ring] --> HUD
```

[Rokid integration notes](docs/ROKID.md)

## Build and contribute

You’ll need JDK 21 and Android SDK 37 to build Core, HUD and Watch. Follow the [build instructions](docs/GETTING_STARTED.md#build-from-source). If you [report an issue](https://github.com/IWhatsskill/JSOS/issues), include your device, JSOS version and what you did before the problem came up.

JSOS is distributed under [AGPL-3.0](LICENSE). See [COPYRIGHT](COPYRIGHT) for attribution and third-party notices.
