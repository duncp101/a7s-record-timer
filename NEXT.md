# Wildeye 0.4: fixes to make (from Duncan's tests of 0.3, 5 Dec 2026)

Waiting on: RECTIMER.TXT from the overnight Test 3 (date trigger + sleep), due the morning of 6 Dec.

## 1. A blocked trigger must never wake the camera
- Seen: outside the time window, a half-press wakes the screen but doesn't record. It should stay fully asleep (sensor off, screen off).
- Cause (from earlier logs): a half-press sends TWO key codes, 516 (half-press, a learned trigger) and 517 (half-press held). 516 is correctly blocked, but 517 isn't a trigger, and any non-trigger key wakes the camera from sleep.
- Fix: while asleep, treat the whole shutter family (516, 517, 518) and every trigger key as triggers. If blocked (outside window, delay, waiting for date), ignore them and stay asleep, including their key-up events. Only other buttons (MENU, ●, arrows) wake the screen without recording.

## 2. Delay Between Shots doesn't seem to stop triggering
- Seen: during the delay, the half-press still "triggers" the camera, even after it has gone to sleep.
- Probably the same cause as 1 (517 waking the screen). Check in the overnight log for "delay between shots: next trigger allowed in" and "ignored while asleep: resting". Make the delay start when the clip ends and survive sleep; show "resting, next shot in X" on wake.

## 3. Start with the menu hidden
- menuVisible = false at launch; MENU shows it.

## 4. Record as fast as possible ("Preparing..." is slower than 0.8)
- "Preparing..." = the video recorder being set up when a trigger arrives (since v0.3 it is set up only on demand; since v0.6 it is released after each clip so the camera could sleep).
- Fix:
  - Keep the recorder armed while awake; release it only when going to sleep (the camera is closed then anyway).
  - Cut the deliberate waits: the 600 ms after prepare and the 300 ms before the record call.
  - On waking from sleep: open the camera, start live view, arm the recorder and record in one go, no extra delays.
- Target: about 0.5 s from trigger to recording while awake; about 1-1.5 s from sleep (the sensor has to power up).

## 5. Camera settings: dials don't change them, and the values shown are wrong
- Cause: Wildeye opens its own camera session. The dials send their turns to Wildeye, not to Sony's normal system, and the session may not use the camera's own shooting settings. **That may mean clips are recorded with different exposure from your camera settings. Check the 0.3 clips.**
- Fix options:
  a) Open the camera with "inherit settings" so the session uses the camera's own mode, shutter, aperture and ISO (Sony's API has setInheritSetting).
  b) Add dial control inside Wildeye, as BetterManual does: front dial = shutter, rear dial = aperture, control wheel = ISO, shown in the bottom bar.
- Do a) first and check the readout matches the camera; add b) so settings can be changed without leaving the app.

## Later / ideas
- If the deep-sleep measurement shows the processor rarely sleeps, try lowering the processor speed through the Tweak app's developer shell (higher risk).
