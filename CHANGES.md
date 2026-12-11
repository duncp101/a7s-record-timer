# Changes

## 2.3
- The trigger log is now TRIGLOG.TXT and TRIGLOG.HTM: the camera's card only accepts short 8.3 file names, so Triggerlog.txt / .html could not be created.
- A failed write no longer clears the stored triggers; events saved by 2.1 are now read too.

## 2.2
- Triggerlog.txt now names the clip each trigger recorded (C0042.MP4 etc.), matched by the clip files' times, and starts with a quick CLIPS list: clip, date, time.
- Stand-out triggers are marked with a star: ones on their own (nothing else within 30 minutes) and ones between 18:00 and 08:00.
- New Triggerlog.html next to it: the same log for a web browser, with the stand-outs in bold red.

## 2.1
- The log on the card is now called WildEye.txt (was RECTIMER.TXT).
- New Triggerlog.txt on the card root: totals at the top (triggers, clips recorded, extended, ignored), then every trigger with its date, time and what set it off. Added to when Wildeye opens and closes; delete the file to start a fresh log.

## 2.0
- Half-pressing the shutter (on the camera, a cable release or the Wild Eye Sentinel) now triggers a clip by default. No need to add it under Add trigger button.
- Trigger lists saved by older versions get the half-press added once, automatically.
- Reset trigger buttons now restores: MOVIE, remote REC, remote START/STOP, shutter half or full press.

## 1.9
- Opening Wildeye yourself never records a clip. Before, if Wildeye had been closed while the camera trap was asleep (by a USB install, the playback button or a battery pull), the next open from the Application List recorded straight away.
- A clip on start-up now needs the trap to have been asleep AND the camera to have brought Wildeye back (a wake / power-on, with Sony's boot extras, or Wildeye left open across a power-off).
- Delay Between Shots and Extend Trigger always start OFF when you open Wildeye; they are only kept when the camera itself restarts Wildeye after Sony's power save.
- Camera model is now read from Sony's own properties (Android reports every Sony camera as "ScalarA"), and only written to the log, no longer shown on screen ("Untested camera: ScalarA" is gone).
- The log now shows the values of the start-up extras, to tell each kind of start apart even more reliably.

## 1.8
- Removed the Time and Date Trigger from the Advanced menu. Dates are now handled by the Wild Eye Sentinel, which can wake the camera from Sony's power save (the camera's own clock can't). A date set in an older version is cleared and its alarms cancelled.
- Sony's power save is no longer held off for a waiting date, so the camera always sleeps in Sony's low-power mode when armed.

## 1.7
- One build for both the Sony a7S (ILCE-7S) and the a7S II (ILCE-7SM2). Wildeye detects the camera at start, shows it in the menu title ("WILDEYE (a7S II)") and logs the model and Android version.
- a7S II: clips follow the camera's own movie settings, so choose XAVC S 4K in the camera's menu for internal 4K.
- Any other camera shows "Untested camera" and is logged.
- a7S II is untested on real hardware: first test notes in the release message.

## Wildeye 1.6

- **Blocked wake from Sony's sleep stays dark.** When a trigger wakes the camera from Sony's power save outside the time window (or during the delay / while a date trigger waits), Wildeye no longer opens the camera or live view: it keeps the screen black, turns the monitor off and goes straight back into its own sleep, so Sony's power save returns about 10 s later (Sony's shortest setting). In 1.5 the screen and live view came on for about 4 s first (seen 9 Dec 09:07). The camera itself still wakes briefly: Sony's system wakes on the button before Wildeye can run, and that can't be blocked from inside the camera.

From the 7-9 Dec log (1.5, real battery): Sony's sleep 22:24-11:27 (13 h) 79%->79%, 13:43-08:01 (18 h) 76%->75%, 09:07-17:59 (9 h) 66%->65%. Each trigger with a 20 s clip about 1%.

## Wildeye 1.5

From the overnight test of 6-7 Dec (1.3, real battery):
- **Date trigger can't wake the camera from Sony's power save.** The trigger was set for 06:30; the camera stayed in Sony's sleep until 08:31 and no alarm arrived (Android's uptime barely moved all night: it was fully suspended). So while a date trigger is waiting, Sony's power save is now kept off again and the camera waits in Wildeye's own sleep, where both alarms work (proved 6 Dec 18:04:50 / 18:05:00). Info text updated: expect roughly 10-20% battery per hour while waiting; use external power for long waits.
- **Sony's power save uses almost nothing:** about 20 h in Sony's sleep across the test for about 1% of the battery. Each trigger (20 s clip + 30 s countdown + 10 s before Sony's sleep) used about 1%.
- Includes 1.4 (delay survives Sony's sleep; blocked wakes go straight back to sleep).

## Wildeye 1.4

- **Delay Between Shots survives Sony's power save.** Waking from Sony's sleep restarts Wildeye; before, that reset the delay to Off and forgot when the last clip ended, so the delay did nothing after a Sony sleep. Now the end of the last clip is saved on the camera's clock, and when Wildeye restarts because the armed camera trap woke up, your Delay and Extend Trigger settings are kept. Opening Wildeye yourself still starts with both Off.
- **Blocked wake from Sony's sleep goes straight back to sleep:** if a wake comes during the delay, outside a time window or while waiting for a date trigger, Wildeye shows "Not recording: ..." for about 3 s and returns to its sleep (then Sony's).

## Wildeye 1.3

- Date trigger wake alarm now goes off **10 seconds** before the set time (was 1 minute); the record alarm is still at the set time.

## Wildeye 1.2

- **Date trigger works from Sony's power save (to be tested).** Two Android alarms go to a receiver registered in the app's manifest, so they're delivered even when Wildeye isn't running:
  1. **Wake**, 1 minute before the date trigger: wakes the camera and opens Wildeye (no clip). Wildeye then stays awake until the date trigger.
  2. **Record**, at the date trigger time: starts the clip.
  While Wildeye is open (Wildeye's own sleep included), an in-app timer is a backup for the record alarm; whichever comes first fires the clip once.
- The alarms are no longer cancelled when Wildeye is paused (that's what Sony's power save does); only exiting with the trash button or turning the date trigger off cancels them.
- Sony's power save is allowed again while a date trigger waits, except in the last 2.5 minutes before it.
- Log lines: `date trigger alarms set: wake ..., record ...`, `DATE ALARM received: wake/fire`, `opened by date trigger alarm`, `DATE TRIGGER fired`.

## Wildeye 1.1

- **Date trigger and Sony's power save:** the 6 Dec test showed the date trigger can't fire while the camera is in Sony's power save (set for 15:40, Sony sleep from 15:33, nothing happened), because Wildeye isn't running then. While a date trigger is waiting, Wildeye now keeps Sony's power save off and uses its own sleep only; once the date trigger has fired, Sony's power save is allowed again. The info text says so.

Results from the same test (1.0): Sony's power save started 6 min after Wildeye's sleep; the camera stayed in it for 3 h 18 min and a half-press woke it and recorded (Wildeye recording 1.8 s after it started). Battery drain could not be measured: on the dummy battery the camera reports a fixed 100%.

## Wildeye 1.0

From the 6 Dec Sony power-save test (Remote Ctrl off, Sony power save 5 min):
- **Record on wake from Sony's sleep.** When Wildeye's countdown finishes, the camera trap is "armed": if the camera then goes into Sony's power save (or is switched off) and comes back, Wildeye records straight away, whichever button woke it (still subject to time windows, delay and date trigger). Opening Wildeye yourself, or waking before the countdown finished, never records. In 0.9 the wake from Sony's sleep was a fresh start that Wildeye took for "opened by you".
- **Sony's sleep always comes after Wildeye's, automatically.** Wildeye holds the camera awake until its own countdown has finished, then allows Sony's power save. So Sony's Power Save Start Time no longer has to be set longer than Wildeye's Sleep After: Sony's time simply starts counting once Wildeye is asleep.
- Live view surface is restored when Wildeye resumes after Wildeye's own sleep.
- `start type:` log line shows `trapAsleep=`.

## Wildeye 0.9

- **Power switch off/on records again.** The 0.8 log showed Android on the A7S is never restarted by the power switch (uptime 10.6 h); the camera suspends it. So 0.7's "Android up less than 40 s" test never matched and switching the camera off and on no longer recorded. Wildeye now notes the clocks when it pauses; if the camera was switched off (or slept) before Wildeye comes back, and Wildeye had been left open, it records. Opening Wildeye yourself after exiting with the trash button still never records. The `start type:` line shows `cameraOffFor=`.

## Wildeye 0.8

- **Sleep After** (new main-menu row under Start Camera Trap): how long the camera trap counts down before sleeping: 10, 15, 20, 30, 45 s, 1, 1.5, 2, 3, 5 or 10 min. Default 30 s; remembered. Changing it restarts the countdown. The countdown in the corner and the Start Camera Trap line show the chosen time.

## Wildeye 0.7

- **No clip when you open Wildeye yourself.** Wildeye only records straight away when the camera has just been switched on (Android up less than 40 s) or woken with Wildeye left open. Opening it from the app menu just shows READY. The log line `start type:` records which it decided and what Sony's launch looked like, so this can be refined.
- **READY in green on the top line**, next to "Wildeye". Other states there too: STARTING (amber), ● REC with time (red), SAVING, NO CAMERA (amber).
- **Sony's own power save allowed while idle** when Start Camera Trap is ON (awake or asleep, never while recording). Before, Wildeye blocked it while awake. If Sony's power-save time is shorter than Wildeye's 30 s, Sony's sleep should now take over; a half-press wakes the camera and Wildeye records.

## Wildeye 0.6

- **Extend Trigger and Delay Between Shots start OFF** every time Wildeye opens. Other settings are still remembered.
- **No more "Not saved":** leaving a time editor with MENU now saves your changes, the same as ●. The help line says so.
- **Live view error:** if live view doesn't start first time (the camera not quite ready), Wildeye tries again after 0.4 s before showing an error. Each attempt is in the log.
- **Messages clear themselves** after about 8 seconds instead of staying on screen.

## Wildeye 0.5

- **Real date and time.** Android's own clock on the camera isn't set (it showed 1970). Wildeye now reads the camera's own clock and time zone (Sony's TimeUtil, the one set in the camera menu), re-reading it on start, on every wake and when the date trigger fires. Used for the clock in the bottom bar, the editors, the time windows, the date trigger and the log timestamps. The session start line now includes the date.
- **Date trigger alarm** is timed on the elapsed clock (runs through sleep), so it no longer depends on Android's wrong clock. Any date trigger set in 0.3/0.4 was saved against the wrong clock: set it again.
- **Power diagnostics (reads only, changes nothing):**
  - On start, a `POWER INFO` block: sleep states the kernel offers, whether `/proc/wakelocks` is readable, the processors, whether processor speed control (`cpufreq`) exists and which of its settings are writable, and which wake locks are held while awake.
  - On every wake, `WAKE LOCKS during sleep`: each wake lock held while Wildeye slept, how long and what share of the sleep, longest first, and which are still held. Nothing runs during the sleep itself: one snapshot going to sleep, one on waking.
- The log's version line now comes from the app itself (0.4 still said 0.3).

## Wildeye 0.4

Fixes from the 0.3 tests and the overnight log of 5-6 Dec 2026:
- **A blocked trigger never wakes the camera.** A half-press sends two signals (516 half-press, 517 half-press held). While asleep, the whole shutter family (516, 517, 518) and every learned trigger now count as the trigger, so outside the time window, during the delay, or while waiting for the date trigger, the camera stays fully asleep (screen and sensor off). Key-ups never wake it. Other buttons (MENU, ●, arrows, dials) still wake the screen without recording.
- **Delay Between Shots** is measured from the end of the last clip. Changing the delay after a clip now applies straight away (in 0.3 it only started from the next clip, which is why the test looked as if it did nothing). The delay is kept in memory, so it resets if Wildeye is closed.
- **Starts with the menu hidden.** MENU shows it.
- **Faster recording.** The recorder is kept ready while awake and re-armed straight after each clip (released only when the camera trap sleeps). The 600 ms "Preparing..." pause and the 300 ms wait after waking are gone. From sleep: open camera, live view, prepare and record in one go. If the camera isn't quite ready, it re-prepares and tries once more after 300 ms. 0.3 measured 2.1-2.6 s from trigger to recording when asleep.
- **Camera settings:** the camera is opened with "inherit settings", so the session should use the camera's own mode, shutter, aperture and ISO. The settings are logged when the camera opens.
- **Dials:** front dial = shutter, rear dial = aperture, any other wheel = ISO (camera in M mode). Locked while recording. Each turn is logged, so the log shows which dial is which.

Overnight 0.3 results (8 h 25 min asleep):
- The trap worked: a half-press after 8 h 25 min woke it and recorded.
- **The processor never deep-slept** (0% of the night). Wildeye's sleep turns off the sensor and screen, but the processor stays fully awake.
- **The battery percentage the camera reports to apps is not real** (fixed 100%, 4000 mV, 23.4 C; only 2 updates all night). Battery use has to be measured from Sony's own battery display before and after.
- The date trigger was not switched on, so it's still untested.

## Wildeye 0.3

New in **Advanced**, each with an info line that appears when the setting is highlighted:
- **Time Window 1 and 2:** filming windows for the day, e.g. 06:00-19:00. Triggers outside every switched-on window are ignored and the camera stays asleep. Windows may cross midnight (21:00-05:00). If both are off, triggers work all day.
- **Time and Date Trigger:** set a date and time, weeks or months ahead. At that moment the camera wakes from Wildeye's sleep and records for the Clip Length. Until then, normal triggers are ignored; afterwards they work as usual (with Start Camera Trap ON it goes back to sleep after 30 s). It uses Android's alarm, which can wake a dozing processor. It only works while Wildeye is open (asleep or awake). **Long waits need external power.**
- **Delay Between Shots:** Off, 1, 5, 10, 15, 30 min, 1, 2, 3, 4, 6, 8, 10 h. After a clip, triggers are ignored (the camera stays asleep) until the delay has passed. The date trigger ignores this delay.

Editing a time: highlight the row and press ●. ◀▶ moves between fields, ▲▼ changes the value, ● saves, MENU cancels. ◀▶ on a Time Window row switches it on or off directly. Minutes step by 15 in windows and by 5 in the date trigger.

Also:
- **Clock** in the bottom bar (HH:mm). The current date and time are shown in the editors and logged when the app opens. **The camera's clock must be set correctly.**
- The top-left corner shows why a trigger would be ignored (waiting for date, resting, outside window).
- **Deep-sleep measurement:** each sleep report now includes `PROCESSOR during sleep: deep sleep X of Y (Z%)`. This compares a clock that always runs with one that pauses when the processor deep-sleeps, so it shows how much of the sleep the processor actually spent switched down.
- A trigger ignored while asleep writes one log line and doesn't wake the camera.

Ideas for later: if the processor rarely deep-sleeps, try lowering the processor speed through the Tweak app's developer shell (higher risk; only if the measurements show it's needed).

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
