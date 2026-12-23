# Scheduled Messages

An Android texting app that can also send texts on a schedule. It's a modified version of
[Fossify Messages](https://github.com/FossifyOrg/Messages), and isn't made or endorsed by the Fossify project.

## Install

1. On your phone (Android 8 or newer), open the [latest release](https://github.com/rtpettman-creator/scheduled_messages/releases/latest)
   and download the `.apk` file under **Assets**.
2. Open the downloaded file. If Android asks, allow your browser to install unknown apps.
   Play Protect may warn that it doesn't know the app; choose to install anyway if you're happy to.
3. Open **Scheduled Messages** and set it as your default SMS app when asked. Your existing texts show up by themselves.

To update, download the newer `.apk` and open it. Your setup is kept.

## What it adds

- **Scheduled texts** to people and groups, with the wording typed in or fetched from a Google Apps Script
- **Auto-replies** by keyword, time of day, while driving, or away from home
- **Folders** with rules and automatic clean-up, plus **quick filters** by people or keywords
- **Tags** on conversations and messages; search with `#tag`
- **Undo send**, with a delay you choose
- **Daily summary** of your texts and who still needs a reply, by notification or email
- **Group pictures** and member counts
- **Backup & restore** of your whole setup

Scripts for the optional Google features are in [apps-script](apps-script).

## Build it yourself

Needs JDK 17 and the Android SDK.

```
./gradlew :app:assembleFossDebug
```

## License

[GPL-3.0](LICENSE), the same as Fossify Messages. Thanks to the Fossify and Simple Mobile Tools contributors.
