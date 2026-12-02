# Wear OS Phone playback

## Apple Watch reference

`SourceManager` persists the playback source. `SourceInterfaceNavigationView` shows Phone and Watch as separate choices and marks the active source. `SourceInterfaceModel` requires Plus for Watch mode and allows Phone mode for free accounts.

`PhoneSourceViewModel` reads Now Playing and Up Next from `WatchDataManager`. It sends playback and queue commands through `SessionManager+Send`. It requests playlist contents, downloads, and files when the user opens those lists. Phone mode has no subscribed Podcasts list.

On the iPhone, `WatchManager` resolves episode IDs through `DataManager`. It controls `PlaybackManager` and publishes snapshots after playback, queue, and sync events. WatchConnectivity carries the messages. The app can use application context for delayed delivery and checks snapshot timestamps to prevent stale state.

`NowPlayingContainerView` shares one screen across playback sources. It shows the source in the navigation title. The main controls page limits the episode title to one line and can scroll. A second page holds secondary actions.

## Android milestone

Play Source offers Phone and Watch. Open it just above Settings in either mode's menu. The title, source badges, and green selected-source indicator follow the Apple Watch app. The indicator uses the original watchOS `now-playing-small` artwork. The source choice persists across app restarts. Changing sources opens the selected mode's menu and leaves the playback session on each device in place.

Phone mode reuses the Wear player container, title display, playback controls, and Effects and Volume button row. The P badge fits beside the subtitle without adding a line. Phone mode skips the watch library refresh on app resume. Existing Watch mode background settings continue to apply.

Phone is available without an account and is selected by default on a new watch install. Watch playback requires an active Plus or Patron subscription on the watch. Play Source disables Watch when the account is ineligible and offers Refresh Account. Phone mode can use the phone’s local library. Cloud-only files still require an eligible phone account. Google Play services restricts the Data Layer to paired apps with matching application IDs and signing keys. Playback messages contain no credentials or media.

### Transport and state

The watch discovers a phone with `PhoneConnectionMonitor`. The versioned playback route uses the existing phone `PocketCastsWearListenerService`. The support-log route stays separate.

The watch registers a callback while Phone mode is visible. It subscribes with a session ID and gets the initial playback snapshot. Each command includes that session ID and the expected episode ID. The phone calls `PlaybackManager` and returns its actual state. The phone also sends snapshots for direct playback changes. Each snapshot carries a revision from the phone's monotonic clock.

The watch keeps the snapshot in memory. It estimates progress locally and freezes progress after a disconnect. On reconnect it gets a new session and reads a new snapshot. A timeout triggers a snapshot request. The watch never repeats the timed-out command.

The phone stores only the node and session IDs to recover after a process restart. It removes a session after a failed callback or unsubscribe. Normal position updates do not trigger network traffic. The phone continues to own audio playback, downloads, and the queue.

## Phone controls and library

Phone and Watch use the same play, pause, and skip button row. They also share the effects controls and podcast background. Phone mode sends skip, speed, trim silence, volume boost, and media volume commands to the phone.

The Phone library reads subscribed podcasts, Up Next, playlists, downloads, files, and Starred from the phone. Podcasts follow the phone’s library sort order. Both modes share podcast artwork, tint, episode rows, playlist covers, and the Files and Up Next empty screens. Phone file rows use the phone's artwork tint with the standard file artwork. Each podcast shows the unarchived episodes in the phone database in the podcast’s episode sort order. Swipe left from the menu to open Now Playing, then left again for Up Next. The menu reuses the Watch mode rows and Settings screen. Its top artwork chip opens Now Playing in both modes. Phone library pages use Wear's swipe-dismiss navigation, and tapping an episode opens its Episode Details page with the play control. Lists request one page at a time. The volume screen uses the watch player’s volume controls and opens Play Source from its device button. The phone checks the session before it serves a page or applies a command.

Phone mode uses the Wear loading wheels while connecting or waiting for library and episode data. Downloads and Starred share Watch mode's empty-list padding so their titles sit below the clock. The watch updates the Phone progress ring once per second while the player is visible. The progress updates use no spring animation. While the phone buffers, the play button shows the Wear indeterminate progress ring. The playback source control is in the volume screen.

Tap the episode or podcast title in Phone mode to open the shared Wear episode details screen. The phone supplies episode data and show notes, then handles stars, archive status, played status, downloads, and Up Next edits. The watch requests details when the screen opens, when playback moves to another episode, and when the phone reconnects. Command replies include the resulting episode data. Show notes load separately and use the stored episode description if the notes request fails. Phone mode can remove the downloaded copy of a personal file when a cloud copy exists.

On the paired Pixel 8 and Pixel Watch 3, tapping the title opened the phone episode, expanding the description showed the notes, and Go to podcast opened the phone's episode list. The device check used read-only actions. All 21 focused playback and protocol unit tests passed.

## Build and device verification

The project uses JDK 21, Gradle 9.9.2, and Android SDK Platform 37. The debug build uses the tracked debug keystore and staging service settings. Use the same build variant on both devices.

```bash
./gradlew :app:assembleDebug :wear:assembleDebug \
  :app:testDebugUnitTest :wear:testDebugUnitTest :modules:features:shared:testDebugUnitTest
```

Both debug APKs assembled and use the same package name and signing certificate. All 130 unit tests passed across the phone, Wear, and shared modules. Spotless passed for the changed Kotlin files.

Both debug APKs installed and launched on emulators. A temporary UI test used sample playback data on the small round Wear emulator.
The test checked both source choices, title visibility, and the play and pause controls.

For the entitlement change, the round emulator verified signed-out startup in Phone mode, the disabled Watch source, and Refresh Account navigation. Local Free and Plus fixtures tested source switching and fallback. The Pixel 8 emulator passed signed-out subscribe, browse, play, and pause through the phone request handler with a local test episode. The probe called the handler directly. The emulators could not establish a Wear OS peer connection, so live Data Layer playback with the new entitlement policy still needs a paired-device test.

A later small round emulator check used sample playback data to verify the shared Effects and Volume row, the menu shortcut back to Now Playing, and the Play Source badges. The playlist and file artwork metadata round-tripped in the protocol tests.

The navigation check used a tinted sample episode to verify the player glow, the Phone menu shortcut to the current podcast, and the path from Podcasts through Episode Details. It also checked swipe-back, the Starred row, and the shared Files and Up Next empty screens.

Assemble `:app:assembleDebugProd` and `:wear:assembleDebugProd`. Install the phone APK on the phone and the Wear APK on the paired watch. Test Phone mode while signed out and with a free account. To test Watch mode, sign in on the watch with Plus or Patron.

1. Load an episode on the phone. Pause it after playback begins.
2. Open **Play Source** on the watch. Select **Phone**.
3. Check the episode title and resume position. Connect earbuds to the phone.
4. Turn off watch Wi-Fi. Lock the phone and let the phone idle.
5. Press **Play** and **Pause** on the watch. Check that only the phone produces audio.
6. Change the episode or seek directly on the phone. Check that the watch updates.
7. Disconnect and reconnect Bluetooth. Check that the watch freezes progress and refreshes after reconnect.
8. Swipe right from **Now Playing**. Open **Podcasts**, select a show, and play an episode. Check that the watch shows the selected episode and the phone resumes from its saved position.
9. Select **Watch**. Check local playback and confirm that the selected source persists after an app restart.

Phone mode requires device verification for background playback start and Bluetooth-only routing. If Android refuses to start the playback service, the watch reports the phone result. The Wear OS emulators cannot verify physical Bluetooth audio routing.

## Pixel Watch 3 performance

With the phone episode paused and the queue empty, each trial opened Up Next and returned to Now Playing five times. Both builds in the table used the same player code with the device button removed from Now Playing. Both used the same package ID and signing key.

| Build | Missed frame deadlines across three trials | Median frame time by trial |
| --- | ---: | --- |
| Regular `debugProd` | 206 of 225 (91.6%) | 69–109 ms |
| Release-style test build | 36 of 625 (5.8%) | 12–15 ms |

A trace from the original debuggable build showed 364 to 429 ms in Compose measurement and layout during three stalls. The watch spent 364 to 420 ms actively executing that work on the UI thread. An earlier cold launch also produced an input timeout while the main thread initialized Sentry.

The release-style test enabled R8 and resource shrinking on the Wear APK, turned off app debuggability, and set the Wear `BuildConfig.DEBUG` constant to false. It kept the `debugProd` app ID, signing, and server settings. The changes were local build settings. ART reported the `verify` filter after installation. This comparison measures the combined effect of the build settings on one navigation path. See the [Wear OS Compose performance guide](https://developer.android.com/training/wearables/compose/performance).

## Follow-up work

1. Verify Phone background playback and Bluetooth-only routing on a paired phone and watch.
2. Add queue edits and an absolute seek control.
3. Review Phone mode for free users as a separate product decision.
