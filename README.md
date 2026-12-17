# Training Calculator for Android

Track strength workouts, HIIT sessions, runs, and walks on your phone. The app saves your training history locally in SQLite, so you can start a workout without an account or a network connection.

## Training and progress

- Build reusable templates, manage exercises, or repeat a previous workout.
- Log sets, reps, and weights. Skipped sets stay in workout history and are excluded from training statistics.
- Run timed HIIT intervals with a warmup, rounds, and cooldown.
- Record outdoor routes with GPS or log a treadmill session. Review personal records and heart rate when available.
- Track weight, body measurements, blood pressure, and progress photos over time.

## Run the app

Clone the project and open the directory containing `settings.gradle.kts` in Android Studio.

```bash
git clone https://github.com/equinoxster/acticity_tracker_android.git
cd acticity_tracker_android
```

1. Install Android SDK Platform 36.1 through SDK Manager and let Gradle sync.
2. Select the `app` configuration and a device or emulator running Android 7.0 (API 24) or later.
3. Click **Run**. Start with a workout template or create an exercise of your own.

## Backups and sync

Use **Settings** to export or import data, configure an SMB share, or connect to the [self-hosted sync server](https://github.com/equinoxster/activity_tracker_backend).

To share your history with the [web dashboard](https://github.com/equinoxster/activity_tracker_web), open **Settings → Account**, enter the server address (for example, `https://192.168.1.20:8443`), and log in. Use the same account in the browser. The address must be reachable from the phone and match the server certificate.

Before changing devices, check the last successful sync and back up any unsynced data. Uninstalling the app removes its local storage.

### REST API Sync Contract

Moves accept an optional `youtube_url` string. A missing field preserves a saved override during sync. When no override exists, Android and web look up the built-in video by move name. An empty string clears the video. Apply server migration `0016_move_videos.sql` before syncing edits.

## Build and check

Run these commands from the repository root with the Android SDK configured.

```bash
./gradlew assembleDebug
./gradlew test
./gradlew lint
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. On Windows, use `gradlew.bat` in place of `./gradlew`.

The app uses Kotlin, Jetpack Compose, and Material 3. Start with [MainActivity.kt](app/src/main/java/fi/okko/training_calculator/MainActivity.kt) for navigation and ViewModel setup.

## License

[MIT](LICENSE)
