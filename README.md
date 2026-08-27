# Training Calculator

Training Calculator is an Android workout tracker for strength and HIIT training.
It stores data locally on your device (SQLite) and can optionally sync backups.

## What you can do

- Log strength workouts with sets, reps, and weight.
- Build reusable workout templates and start sessions from them.
- Run HIIT workouts from HIIT templates (with warmup, rounds, and cooldown).
- Manage your move library (create, edit, enable/disable).
- Review workout history and reuse old workouts.
- View stats for training progress and move-level trends.
- Export/import data and use optional SMB or REST sync from Settings.

Skipped planned sets in template copy mode are saved in workout history, but excluded from workout and move statistics.

## Install and run with Android Studio

### Requirements

- Android Studio (latest stable recommended)
- Android SDK installed (via Android Studio SDK Manager)
- A device or emulator (Android 7.0+ / API 24+)

### Steps

1. Open Android Studio.
2. Select **Open** and choose this folder:
   - `/home/okko/AndroidStudioProjects/Training_calculator`
3. Wait for Gradle sync to finish.
4. Select a connected device or start an emulator.
5. Click **Run** (green play button).

## Optional command-line build check

From the project root:

```bash
./gradlew assembleDebug
```

This builds a debug APK and confirms the project compiles.

## Notes

- This repo contains only the Android app (no backend server).
- If README details ever conflict with the app behavior, code is the source of truth.

