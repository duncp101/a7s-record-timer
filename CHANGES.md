# Changes

## Wildeye 0.2

- **Battery:** the app now listens for the camera's battery updates, the way Sony's own apps do, and no longer asks for a possibly stale reading. Each real change is logged as `BATTERY update from camera`. While asleep the values are only kept in memory (nothing is written); the sleep report on wake uses them. The log also says how many updates the camera has sent. If that number never rises, the A7S isn't reporting real battery levels to apps.
- Tested in CameraTrap 0.1: Sony's monitor-off works on the A7S, so the screen goes fully dark in sleep.

## Wildeye 0.1 (based on CameraTrap 0.1)

The app is renamed **Wildeye** and has its own icon (Viewfinder REC: white focus brackets around a red record dot). The internal package name is unchanged, so it installs over Record Timer and CameraTrap.

Screen:
- **Top-left corner:** "Wildeye", the status (READY / ● REC with elapsed time and time left / SAVING) and messages.
- **Top-right corner:** when the camera trap is on, a **CAMERA TRAP - sleep in 30s** countdown. It resets whenever a button is pressed or a clip ends.
- **Bottom bar:** the camera's own settings, as in normal live view: shutter speed, aperture, ISO, exposure compensation, clip length and battery %. These update live when you change them on the camera.

Menu, near the bottom, headed WILDEYE:
- **Clip Length**
- **Extend Trigger:** ON = a trigger during a clip restarts its countdown; OFF = the trigger is ignored. "Stop early" is removed.
- **Start Camera Trap:** ON = sleeps after 30 seconds idle (always 30 s); OFF = stays awake.
- **Advanced ▶**, which opens:
  - If camera powers down: record on wake-up / just wait
  - Add trigger button
  - Reset trigger buttons
  - Back
  - the list of trigger buttons

Controls: ▲▼ choose, ◀▶ change, ● select. MENU hides the menu (in Advanced it goes back). Trash exits.

Settings carry over. An old "Stop early" setting becomes Extend Trigger OFF; any old sleep time becomes Camera Trap ON. The log file is still RECTIMER.TXT.

## CameraTrap 0.1 (based on Record Timer v0.8)

The app is renamed **CameraTrap**. It keeps the same internal package name (`com.github.recordtimer`), so it installs over Record Timer and keeps your settings and learned trigger buttons. On the camera it now appears in the Application List as **CameraTrap**.

Changes since v0.8:

- **Nothing runs while asleep.** When the camera goes to sleep, the app reads the battery once, then stops all its timers: debug heartbeats, battery logging and the idle check. Nothing runs again until a button is pressed.
- **Sleep report on waking.** On wake (or on exit while asleep), the app reads the battery again and writes a `SLEEP REPORT` line to `RECTIMER.TXT`. The report gives time asleep, battery % before and after, % used, % per hour (after 15+ minutes of sleep), estimated hours a full battery would last asleep, and the voltage change. A short version shows on screen.
- **Battery logging while awake.** One `BATTERY` line a minute, giving %, voltage, temperature, charger and state (AWAKE / RECORDING). It is also logged when the app opens, goes to sleep and closes.
- **Name and version:** CameraTrap 0.1 (internal versionCode 11). The APK is `CameraTrap-0.1-debug.apk`.

Unchanged from v0.8: timed clips, trigger buttons, the Sleep when idle setting, wake-on-trigger recording, the live view rebuild after waking, the monitor-off attempt and the black sleep screen.

## Going back to the working v0.8

The known-good Record Timer v0.8 is kept in two places:

- **Branch `record-timer-v0.8-working`.** This is the exact v0.8 source. To build from it, open the repository's **Actions** tab, choose **Build APK**, then **Run workflow**, pick the branch `record-timer-v0.8-working` and run it. To continue development from v0.8 instead, work on that branch.
- **`releases/RecordTimer-0.8-working.apk`.** This is the v0.8 APK as tested. Install it with:
  `sudo ./pmca-console-v0.18-osx install -f RecordTimer-0.8-working.apk`

v0.8 has a lower internal version (8) than CameraTrap 0.1 (11). If the camera refuses to "downgrade", remove the app first (MENU, then Application, then Application Management, then Manage and Remove) and install v0.8 again.

## Earlier versions

- v0.8: rebuilds the preview surface on wake, tries switching the monitor off, black sleep screen.
- v0.7: the app's own sleep (camera off, screen dark); a trigger wakes it and records.
- v0.6: releases the recorder so the camera can sleep; MOVIE can wake the camera; logs settings and auto power-off.
- v0.5: 16-bit screen mode like Sony's apps; recorder and timing on a background thread (fixed the freeze).
- v0.4: log kept in internal memory and copied to the card only when safe.
- v0.3: recorder set up only when triggered; heartbeat and key logging.
- v0.2: log file on the card; all errors caught.
- v0.1: first version.
