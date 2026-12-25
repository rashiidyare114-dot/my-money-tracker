# My Money Tracker – EVC Plus & eDahab

Android application built with Kotlin and Jetpack Compose.

## Features in this starter build
- Reads matching EVC Plus and eDahab SMS messages after the user grants SMS permissions.
- Imports matching messages already on the phone when Sync SMS is tapped.
- Adds new matching incoming SMS messages automatically while the app is installed and permitted.
- Separates EVC Plus and eDahab transaction totals.
- Shows received, sent, net movement and transaction history.
- Stores imported transactions locally on the phone.
- Exports transaction history as CSV, which can be opened in Microsoft Excel.

## Important notes
- The displayed net movement is calculated from imported transaction messages. It is not guaranteed to equal the provider's live wallet balance.
- SMS parsing depends on the exact wording used by the mobile-money provider. Review imported transactions against the original SMS messages.
- SMS access is sensitive. The app requests permission only so it can identify wallet transaction messages. It does not send SMS content to a server.
- This project is configured for direct installation/testing and is not configured for Google Play publication.

## Package
`com.mymoneytracker.app`

## Build
Open the project in Android Studio, allow Gradle sync, then use Build > Build Bundle(s) / APK(s) > Build APK(s).
