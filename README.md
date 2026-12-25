# My Money Tracker

Android app for importing EVC Plus and eDahab transaction SMS messages.

## Build
- Java 17
- Gradle 8.9
- Android Gradle Plugin 8.7.3
- Kotlin 2.0.21

The GitHub Actions workflow builds a debug APK after files are pushed to `main`.
The APK is available under Actions → successful workflow run → Artifacts.

## Important
SMS access is sensitive and requires explicit Android permission. The app stores parsed
transactions locally. The displayed totals are calculated from messages successfully
recognized by the parser and are not a live balance from EVC Plus or eDahab.
SMS formats can vary; check imported values against original messages.
