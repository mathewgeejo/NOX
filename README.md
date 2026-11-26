# NOX

[Download the signed Android preview](dist/NOX-0.1.0-preview-universal.apk) · [SHA-256 checksum](dist/NOX-0.1.0-preview-universal.apk.sha256)

Native OLED-black Android music player preview. Connect Google to browse accessible playlists and liked videos, or import the English **music library songs** CSV from Google Takeout. Playlist entries retain their YouTube video IDs and order. Refresh replaces the previous Google snapshot after every page succeeds. Library options include text search, sync and import coverage, and appearance settings.

Use **Open player → Add audio** to select recordings from an Android document provider. Tap a queue entry to play it. Long-press an entry to move or remove it. The Media3 playback service handles the queue, seeking, shuffle, repeat, Android media controls, and playback while the screen is off. Options includes listening time by period, private listening, and mixes from selected device audio. Weekly mixes favor less-heard recordings and keep the same edition through Sunday. On Repeat and Rediscover need at least ten eligible recordings.

## Run the prototype

Open this directory in Android Studio with JDK 17 and Android SDK Platform 35. The app supports Android 8 or later. Live sync needs Google Play services. In your Google Cloud project enable YouTube Data API v3, configure the OAuth consent screen and its test users, and register an Android OAuth client for package `music.nox.android` and the SHA-1 fingerprint of your APK signing certificate. Google Play services obtains a short-lived token on the device. CSV import works independently of that setup.

Developer builds use `music.nox.android.dev` and require their own OAuth registration. For a signed preview build, set `NOX_SIGNING_STORE` to the path to the owner keystore and `NOX_SIGNING_PASSWORD` to its password in the build process environment. The alias is `nox`. Run `gradlew.bat :app:testReleaseUnitTest :app:assembleRelease` and verify the output with Android Build Tools `apksigner verify --verbose --print-certs`. Keep the keystore and a recoverable password backup outside the project for future upgrades.

The delivered preview uses certificate SHA-1 `7D:22:AD:35:7F:72:11:57:4E:F2:BB:8E:9C:C8:8A:58:10:62:FA:8A`. On the build computer the key is in `%LOCALAPPDATA%\NOX\signing\nox.p12`, with its Windows user-protected password in the sibling `password.dpapi` file. The protected password is tied to the Windows user profile. Back up the keystore and its recoverable password before moving to another computer. Run `scripts/verify-preview.ps1` after a signed build to verify the signature and package and produce the APK and checksum in `dist`.

## Playback gate

A playlist entry identifies a recording. Google's public API does not grant standalone ad-free, screen-off YouTube audio playback in NOX. A YouTube Music account alone is the product requirement. Catalog playback needs an authorized integration with those capabilities and device verification before release. Imported YouTube entries display their recording ID and playback status. The preview's independent audio player uses files explicitly selected on the device.

Google documents [Android authorization](https://developer.android.com/identity/authorization), [YouTube Music exports](https://developers.google.com/data-portability/schema-reference/youtube), and [playback restrictions](https://developers.google.com/youtube/terms/developer-policies-guide).

## Jam coordination service

The `jam` directory contains the Node.js room service and its local two-client integration test. Inside that directory run `npm ci`, `npm test`, and `npm start`. The service binds to loopback port 8080 by default. Configure `HOST` and `PORT` for the target host and terminate TLS at its reverse proxy before making it accessible to phones.

Create a room with `POST /rooms` and a JSON `name`. Join with `POST /join`, a `name`, and either the `code` or the `invite`. The response contains the room ID, member ID, and a member-specific bearer token. Connect a WebSocket to `/rooms/{room}` with that token in its Authorization header. The server sends a snapshot on connection and after each accepted command. Send the current revision and a unique command ID. Clients can add recording IDs and report readiness. Hosts can move or remove entries, schedule transport, set guest permissions, and end the room. Rooms live in memory. Server restarts close active rooms. A public endpoint, Android room controls, and synchronized playback on real phones are still pending.
