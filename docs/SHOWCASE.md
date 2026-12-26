# See JSOS V2 in action

[Watch the cross-device demo](videos/jsos-v2-demo.mp4) · [Set up a release](GETTING_STARTED.md)

The gallery uses native Android UI renders with demo data. The agent and model names show an example gateway configuration.

## Follow one session across devices

![The same release review session in JSOS Core, HUD, and Watch](images/v2-hero.webp)

## Change a plan mid-reply

The walking route is still coming in. The train question is queued for later. The text in the composer adds a time limit to the walk when you tap **Steer reply**.

<img src="../design/phone/src/test/roborazzi/com.jsos.design.phone.screens.ChatScreenScreenshotTest.steerDuringReply.png" alt="Core showing separate Steer reply and Stop reply controls and a queued question" width="320">

On the glasses, a check mark means that setting is in effect. Here, alerts are still on. The ring has moved the outline to **1 hour**. One tap will start the quiet period.

<img src="../design/hud/src/test/roborazzi/com.jsos.design.hud.render.HudDocumentRendererTest.rendersQuietHours.png" alt="Do not disturb with Off checked and 1 hour highlighted on the HUD" width="420">

[Try the controls](GETTING_STARTED.md#while-an-answer-is-coming-in)

## Read a chart on the go

Here the agent checked a week of rides. Tap **Tool activity** in Core to see which command produced the chart. The skipped step is marked separately. The glasses show the chart in green, with the answer underneath it.

<table>
<tr>
<td align="center"><img src="images/v2-tool-activity.png" alt="The expanded tool activity and weekly chart in Core" width="265"></td>
<td align="center"><img src="images/v2-image-reply.png" alt="A weekly ride chart and its caption in Rokid Chat" width="310"></td>
<td align="center"><img src="images/v2-image-open.png" alt="The chart and caption in Open view without a frame" width="310"></td>
</tr>
</table>

[How to open a picture or inspect a tool call](GETTING_STARTED.md#inspect-a-reply)

## Compare Core color themes

In **Core → Settings → Appearance**, use **Color theme** to choose **Absolutely**, **Polarlicht**, **Aprikose**, or **Kobalt**. Absolutely is the default dark theme with a warm accent. Polarlicht uses teal, Aprikose uses a light warm palette, and Kobalt pairs a deep blue base with lime accents. Each screenshot shows the same chat.

![The same Core conversation in Absolutely, Polarlicht, Aprikose and Kobalt](images/v2-core-appearances.webp)

## Choose a workspace agent

**Core · Chat actions · Switch agent** opens the enabled agents from your gateway. Use the composer model control to browse the provider groups. Gateway configuration determines Codex and Claude access, model availability, and reasoning options.

![The agent list with OpenClaw, Codex, and Claude, and the model provider picker](images/v2-agents.webp)

[See the session picker and agent chats on the HUD](../README.md#work-with-openclaw-codex-and-claude)

## Make the HUD yours

Open **Core → Settings → Appearance → HUD layout** to choose how the conversation appears on the glasses. **Rokid Chat** shows the framed panel and **Open view** shows the transcript without the outline. In either layout, choose the **Rokid** or **Arc** menu style to use **Voice only** from the chat tools. Choose **Show chat panel** to see your transcript again during the same conversation.

![Rokid Chat, Open view and Voice only rendered by the green monochrome HUD](images/v2-hud-views.webp)

The layout picker also offers **Current layout**, **Focus**, and **Conversation**. These change how the chat is presented. **Menu style** is a separate choice between **Classic**, **Rokid**, and **Arc**.

![Current layout, Focus and Conversation with the same example chat](images/v2-hud-layout-presets.webp)

Use **HUD position** to move the panel within the glasses’ display area. The examples below use the same small panel at the top, middle, and bottom. **Display** also offers reading size controls.

![The same small HUD panel at the top, middle and bottom of the display](images/v2-hud-positions.webp)

**Chat & notifications** controls your own messages, how you send a draft, and companion notices. **Voice & audio** controls read-aloud, voice provider, and where the sound plays. Ring and AR tools have their own settings groups. All HUD examples use the glasses’ green monochrome palette.

![Native HUD settings panels for Display, Chat & notifications, and Voice & audio](images/v2-hud-settings.webp)

## Read and act on the glasses

Choose the framed layout or clear view, then browse the conversation with your configured glasses controls or ring. **Ask User** presents a question from the gateway. **Approvals** show the requested action before you confirm. **Keep listening** stays on the active normal chat until you stop the microphone from the chat tools.

![Framed chat, clear view, Ask User and approval shown as separate HUD views](images/v2-hud-workflow.webp)

## Switch between Hi Rokid and JSOS

Use the native Rokid features through Hi Rokid and return to JSOS when you want the agent chat. Both apps can stay installed. In JSOS, reopen the HUD to continue your current session. [Switching and reconnection steps](GETTING_STARTED.md#switch-between-hi-rokid-and-jsos)

## Continue on the watch

Open the active session on the paired Wear OS watch. Core handles the connection to the gateway. Available read-aloud and dictation controls depend on the device and linked session.

![Release review results on JSOS Watch](images/v2-watch.webp)
