# JSOS V2

JSOS connects your own OpenClaw gateway to an Android phone, compatible Rokid glasses, and a paired Wear OS watch. Switch agents and sessions in Core, read replies on your glasses, and open the active chat on your wrist.

> This README describes the V2 release candidate. Use the release notes for the build you intend to install to check supported devices, installation packages, and checksums.

## One chat across three devices

| App | Device | What you can do |
| --- | --- | --- |
| **JSOS Core** | Android phone | Connect to your gateway, choose an agent and session, and exchange messages. Core links the phone to your glasses and watch. |
| **JSOS HUD** | Compatible Rokid glasses | See the chat and connection status. Browse the conversation with supported glasses controls or a configured ring. |
| **JSOS Watch** | Paired Wear OS watch | Open the active chat and read replies on your watch. Core handles the gateway connection. |

## Development previews

These previews show earlier development builds. The HUD and Watch renders use sample data.

| Core access menu | HUD chat and navigation |
| --- | --- |
| <img src="docs/images/v2-core.webp" alt="JSOS Core access menu" width="270"> | <img src="docs/images/v2-hud.webp" alt="JSOS HUD chat with a test notification and navigation" width="182"> |

![Deck, Live Talk, and controls on JSOS Watch](docs/images/v2-watch.webp)

[HUD chat sizing](docs/images/v2-hud-chat-size.webp) · [Glasses launcher](docs/images/v2-hud-launcher.webp) · [Voice indicator](docs/images/v2-hud-voice.webp)

[Illustrated V2 trailer](docs/videos/jsos-v2-trailer.mp4) · [Illustrated HUD walkthrough](docs/videos/hud-journey.mp4)

[Gallery](https://github.com/IWhatsskill/JSOS/tree/9b31551b5205e8d90420fbfec30e9f4e66f40374/docs/images) and [demo video](https://github.com/IWhatsskill/JSOS/blob/9b31551b5205e8d90420fbfec30e9f4e66f40374/docs/videos/JSOS-showcase.mp4) from the previous public release.

## Install and get started

You'll need an Android phone, an OpenClaw gateway the phone can reach, and credentials for that gateway. The glasses and watch are optional. Use the installation method for each device and choose packages from the same release. The release notes list supported devices, the source revision, and package checksums.

1. **Start with Core.** Connect to your gateway and approve the device through the gateway if it asks. Open a session, send a short text message, and wait for a reply.
2. **Connect HUD.** Pair compatible glasses using the Rokid connection method described in the release notes. Check **HUD Link** in Core, then open the chat on your glasses.
3. **Open Watch.** While Core is connected to the gateway, start JSOS on your paired watch. Check that the watch shows the same session and latest reply.

Core and Watch must share an application ID and signing certificate to connect. If JSOS is already installed, keep the app and its data on the device until the release notes confirm an upgrade path for your package ID and signing certificate. See the [getting started guide](docs/GETTING_STARTED.md) for the full setup.

## Vibe on the go

Keep working in the same session when you switch from your phone to your glasses. Supported OpenClaw gateways can send questions and approval requests to the HUD.

- **Ask User** asks you to make a decision about the task. “Should I update just the layout, or the copy as well?” Choose one of the offered answers on the glasses. If the question accepts free text and speech recognition is configured, you can dictate your answer.
- **Approvals** ask for permission to perform a specific action. “May I run this test command?” Review the request in Core or on your glasses. On the HUD, you can decline or choose **Allow once** if the gateway offers it.

## Sessions, models, and data

Your gateway provides sessions and replies. In Core, you can choose from the available models. The options and reasoning levels you see depend on your gateway and the active session.

Core connects to the gateway address you configure. Messages and selected attachments go to that gateway. Connecting devices may require Bluetooth permissions. Voice and camera features require their respective permissions. Whether any other services process data depends on the feature you use and your gateway configuration.

## Test and share feedback

Test a text chat on your phone first, then open the same session on another device. If a supported question appears, read the offered options on the HUD and answer it there. Use non-sensitive test data.

In a bug report, include the device model, package version, installation method, what you expected, and the last step that worked. Keep credentials, personal messages, private gateway addresses, and device identifiers out of public reports.

## Development

The source tree contains Core in `app/phone`, HUD in `app/hud`, and Watch in `app/watch`. `core/protocol` defines communication between devices, and `core/hud-document` describes what the glasses display. See [Build from source](docs/GETTING_STARTED.md#build-from-source) for build requirements and [Rokid integration](docs/ROKID.md) for SDK dependencies.

## License

The public source is licensed under **AGPL-3.0**. See [LICENSE](LICENSE) for the license text and [COPYRIGHT](COPYRIGHT) for attribution and third-party notices. Parts of JSOS build on [Clawsses by Pohlster BV](https://github.com/dweddepohl/clawsses).
