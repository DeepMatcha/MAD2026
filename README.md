# MOA · MAD2026

MOA is an Android planner for students at Chung-Ang University. It brings eClass announcements, assignments, a weekly timetable and personal notes together. When a deadline changes, you can check the original announcement and decide whether to update your planner.

**[Download the signed APK for Android](https://raw.githubusercontent.com/DeepMatcha/MAD2026/main/MAD2026-0.1.9.apk)** · Version 0.1.9 · 67.2 MiB · Android 8.0 (API 26) or later

The [APK](./MAD2026-0.1.9.apk) is also in the repository root. Open it on an Android device to install the app. Look for **MAD2026** in the app drawer. The built-in demo works without a school account, API key or model download.

## Try a deadline change

1. Select **Continue with demo data**. If **Choose courses to sync** appears, tap **Skip**. Notifications are optional.
2. On **Home**, open **View original** under *Prototype submission update*. The announcement moves the deadline for *App Prototype Submission* from tomorrow at 18:00 to the following day at 18:00, Korea time.
3. Close the announcement and tap **Review** in the amber banner. Tap the assignment title to see the date currently saved in the planner, then go back.
4. Choose **Apply new date** → **View assignment**. Check the new deadline in **Weekly** and **Notes** → **Mobile App Development**. If the date falls in the next week, advance the timetable by one week.

**Keep current** preserves the previous date. Both choices affect only the planner. To repeat the demo, select **Demo account** → **Exit demo** and enter the demo again. This resets the sample assignments and summary.

## Planner features

| Screen | What you can do |
| --- | --- |
| Home | Read the latest announcement, review date changes, select a day and check assignment counts. |
| Weekly | Switch between **Timetable** and **Tasks**, add personal events, and search the current CAU timetable or enter classes manually. |
| Notes | Browse course folders, read school notices, and create personal notes with optional dates and times. Dated notes also appear on the calendar. |
| Settings | Choose courses to sync, check sync status, configure reminders and control whether completed items are visible. |

For your own courses, enter a personal eClass access token on the sign-in screen and select **Connect**. Use **Settings** → **Sync status & courses** to manage the connection. Course materials and submission status depend on what your account can access.

## Optional AI features

Open **AI Summary** with the sparkle button on Home. You can summarize selected course material, paste text or analyze text-based PDFs. Home shows **Source excerpt** when a generated summary is unavailable.

| Mode | Setup and behavior |
| --- | --- |
| On device | Download **Gemma 4 E4B** in the app. The model needs a supported 64-bit device, a 3.66 GB download and additional cache space. Once installed, it can summarize offline. |
| Personal server | Select **OpenAI-compatible personal server** → **Personal server settings**. Enter your server URL and any required credentials, then choose **Save server** and **Test saved connection**. Use HTTPS when sending private materials. |
| AI off | Turn off **Enable AI**. You can still read announcements, review deadlines and use the planner. |

Automatic Home summaries require separate permission to send the latest announcement title and text to a personal server. After setup, re-enter the demo to watch a fresh summary appear. **Cached** marks a reused result. **View original** highlights a matching passage when available.

The date review uses the assignment record from eClass. AI summarizes the announcement, and you decide whether to apply the date. **Use Canvas questions by default** is a separate option for asking about current courses, submissions and accessible documents. Relevant course text is shared with the configured server.

## Build and test

Use JDK 17, Android SDK Platform 36 and Build Tools 36.0.0. Open the repository root in Android Studio or set `ANDROID_HOME` and run the Gradle wrapper.

```sh
./gradlew :app:assembleDebug testDebugUnitTest :app:lintDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. It uses a different signing certificate from the downloadable release. Use a separate device or emulator if you want to keep the release installed.

| Module | Responsibility |
| --- | --- |
| [app](app/) | Kotlin and Jetpack Compose screens, navigation and Android lifecycle |
| [contract](contract/) | Shared models, repository interfaces and error types |
| [backend](backend/) | Local storage, Canvas synchronization, notifications and personal server requests |
| [demo-data](demo-data/) | Synthetic courses and assignments held in memory |
| [on-device-litert](on-device-litert/) | Model download, verification and on-device inference with LiteRT-LM |

<details>
<summary>Verify the release APK</summary>

Package `org.deepmatcha.mad` · Version code `10`

```sh
sha256sum MAD2026-0.1.9.apk
apksigner verify --verbose MAD2026-0.1.9.apk
```

Expected SHA-256

```text
e4fc189386257da8d333facc238752aa1f2d3646e445399a4e841a867bdad7d5
```

</details>

[API contract](API.md) · [AI setup and behavior](docs/on-device-summary.md) · [On-device requirements](on-device-litert/README.md) · [MIT license](LICENSE)
