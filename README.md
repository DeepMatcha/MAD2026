# MOA · MAD2026

**Mobile App Development · Fall 2026 · Chung-Ang University · Team 11 (NAYA)**

MOA is an Android planner for Chung-Ang University students. It brings eClass announcements and assignments together with your weekly timetable and course notes. If an instructor moves a deadline, you can read the original announcement, compare the two dates and decide whether to update your planner.

**[Download the signed APK for Android](https://raw.githubusercontent.com/DeepMatcha/MAD2026/main/MAD2026-0.1.9.apk)** · Version 0.1.9 · 67.2 MiB · Android 8.0 (API 26) or later

The [APK](./MAD2026-0.1.9.apk) is also in the repository root. Open it on an Android device to install the app. Look for **MAD2026** in the app drawer. The [built-in demo](#try-a-deadline-change) works without a school account, API key or model download.

## App screenshots

| Home | School sync | Note editor | Reminder settings |
| :---: | :---: | :---: | :---: |
| [<img src="docs/screenshots/home.png" width="210" alt="Home calendar with assignment counts for the selected day">](docs/screenshots/home.png) | [<img src="docs/screenshots/school-sync.png" width="210" alt="School Sync with a separate switch for each course">](docs/screenshots/school-sync.png) | [<img src="docs/screenshots/note-editor.png" width="210" alt="Lab report draft with a course folder, date and time">](docs/screenshots/note-editor.png) | [<img src="docs/screenshots/settings.png" width="210" alt="Settings with a reminder set for one hour before the deadline">](docs/screenshots/settings.png) |

## Key features

| Feature | What you can do |
| --- | --- |
| Daily overview | Read the latest announcement on **Home** and select a day to see what's due. Hide completed items in **Settings** to focus on unfinished work. |
| Assignment tracking | Use **Mark as done** to track your own progress. **Submitted** means eClass has recorded your submission. |
| Deadline changes | Compare the saved deadline with the new date from eClass. Choose **Keep current** or **Apply new date** without changing the course record. |
| Weekly timetable | Switch between **Timetable** and **Tasks**. Search the current CAU course schedule, enter classes manually or add personal events. |
| Course notes | Read notices and create, edit or delete personal notes in each course folder. Add a date and optional time to see a note on **Home** and **Weekly**. |
| Account and sync | Choose which courses to sync and how often. Retry a failed sync, replace your access token or sign out on this device. |
| Reminders | Turn on notifications for new assignments and choose how far in advance to receive deadline reminders. |
| [AI summaries](#optional-ai-features) | Summarize announcements and assignment descriptions. For dates found in text-based PDFs, check the quoted passage and page number. |

For your own courses, enter a personal eClass access token on the sign-in screen and select **Connect**. Use **Settings** → **Sync status & courses** to manage the connection. Course materials and submission status depend on what your account can access.

## Team NAYA

NAYA stands for *No Apple Yes Android*.

| Member | Role | Contributions |
| --- | --- | --- |
| Ryu Soojung | Frontend | Home, course folders, note editor and AI Summary screen |
| Choi Seongwook | Frontend | Weekly timetable, sign-in, settings and course sync screens |
| Ryu Seungwoo | Backend | Local storage for personal events and notes, deadline reminders and app testing |
| Park JuHyeong | Backend | eClass synchronization, on-device AI and app integration |

## Try a deadline change

1. Select **Continue with demo data**. If **Choose courses to sync** appears, tap **Skip**. Notifications are optional.
2. On **Home**, open **View original** under *Prototype submission update*. The announcement moves the deadline for *App Prototype Submission* from tomorrow at 18:00 to the following day at 18:00, Korea time.
3. Close the announcement and tap **Review** in the amber banner. Tap the assignment title to see the date currently saved in the planner, then go back.
4. Choose **Apply new date** → **View assignment**. Check the new deadline in **Weekly** and **Notes** → **Mobile App Development**. If the date falls in the next week, advance the timetable by one week.

**Keep current** preserves the previous date. Both choices affect only the planner. To repeat the demo, select **Demo account** → **Exit demo** and enter the demo again. This resets the sample assignments and summary.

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
