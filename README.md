# NOX

Native Android library prototype for the NOX playback feasibility test. Connect Google to browse your accessible YouTube playlists and liked videos, or import the English **music library songs** CSV from Google Takeout. Playlist entries retain their YouTube video IDs and order. Refresh replaces the previous Google snapshot after every page succeeds. Imported data stays in private app storage and can be cleared from the library screen.

## Run the prototype

Open this directory in Android Studio with JDK 17 and Android SDK Platform 35. The app supports Android 8 or later. Live sync needs Google Play services. In your Google Cloud project enable YouTube Data API v3, configure the OAuth consent screen and its test users, and register an Android OAuth client for package `music.nox.android` and the SHA-1 fingerprint of your APK signing certificate. Google Play services obtains a short-lived token on the device. CSV import works independently of that setup.

## Playback gate

A playlist entry identifies a recording. Google’s public API does not grant standalone ad-free, screen-off audio playback in NOX. A YouTube Music account alone is the product requirement. Playback therefore needs an authorized integration with those capabilities and device verification before release. The current prototype displays the recording ID and playback status for each entry. Jams, discovery, playback statistics, customization, and release packaging follow that gate.

Google documents [Android authorization](https://developer.android.com/identity/authorization), [YouTube Music exports](https://developers.google.com/data-portability/schema-reference/youtube), and [playback restrictions](https://developers.google.com/youtube/terms/developer-policies-guide).
