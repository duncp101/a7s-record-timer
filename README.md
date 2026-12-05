# Wildeye (formerly Record Timer / CameraTrap) for the Sony A7S

A PlayMemories-style camera app that runs **inside** the original Sony A7S (ILCE-7S). It adds its own menu with a clip-length setting:

- press your wired remote (or the MOVIE button) and the camera starts recording
- it stops by itself after the length you set (5 s to 29 m 50 s)
- optionally, let the camera sleep between triggers and have the app come back and record when the camera wakes up

**Status: untested on a real camera.** It is built on the same video-recording calls Sony's own camera apps use, and the code compiles against the Android 2.3 platform the A7S runs. It has not been run on an A7S yet. Test it on the bench first, not on a shoot.

## 1. Build the app file (APK)

Easiest, with no software on your computer:

1. Make a free GitHub account and create a new repository, e.g. `a7s-record-timer`.
2. Upload everything in this folder to it, including the hidden `.github` folder.
3. Open the **Actions** tab. The "Build APK" job runs by itself (or press **Run workflow**).
4. When it finishes, open the run and download **RecordTimer-apk**. Inside is `RecordTimer-0.1-debug.apk`.

Alternatively, open the folder in Android Studio and build it there.

## 2. Install it on the A7S

Use Sony-PMCA-RE (github.com/ma1co/Sony-PMCA-RE), the community tool that installs PlayMemories apps:

1. On the camera, set **USB Connection** to **Mass Storage**.
2. Connect it to your computer with a USB cable.
3. In **pmca-gui**: on the **Install app** tab, tick **Select an apk**, click **Open apk...**, choose the file, then press **Install selected app**.
   Or from the command line: `pmca-console install -f RecordTimer-0.1-debug.apk`
4. Unplug. The app is now under **Application List** on the camera as **Record Timer**.

To remove it, use the camera's Application List or Sony-PMCA-RE.

## 3. Using it

Open **Record Timer** from the Application List. You get a live view with a menu at the bottom:

| Control | Action |
|---|---|
| ▲ ▼ | choose a setting |
| ◀ ▶ | change it |
| ● (centre) | run the selected item |
| MENU | hide or show the menu |
| Trash button | exit the app |
| Wired remote / MOVIE button | start a clip |

Settings (kept between uses):

- **Clip length**: 5 s to 29 m 50 s. The A7S cannot record longer than 29:59 per clip.
- **Trigger while recording**: *Stop early*, *Extend clip* (the countdown restarts, which works well with a motion trigger), or *Ignore*.
- **While waiting**: *Stay awake* (default; the camera never sleeps while the app is open) or *Allow camera sleep*.
- **On wake-up**: with sleep allowed, choose whether the app should *Record a clip* as soon as the camera wakes, or *Just wait*.
- **Add trigger button**: select it, press ●, then press the button on your remote. The app learns that button.
- **Reset trigger buttons**: goes back to the defaults: MOVIE button, remote REC, remote START/STOP and shutter full press.

## 4. First test on the bench

1. Set the camera's movie format and settings first (XAVC S / AVCHD, frame rate, etc.). The app records with whatever the camera is set to.
2. Open the app and set the clip length to 10 s. Press the camera's **MOVIE** button. You should see "● REC" and a countdown, and a clip should appear in playback.
3. Plug in your wired remote and press its REC button. If nothing happens, use **Add trigger button** and press the remote's button again. The app learns whatever code that remote sends.
4. Sleep test: set *While waiting* to *Allow camera sleep* and *On wake-up* to *Record a clip*. Let the camera go to sleep, press the remote, and check whether the app comes back and records.

Please note the results of step 4. The wake-up behaviour is the least certain part. If the remote can't wake the camera, use *Stay awake* with a big battery or a dummy-battery power supply.

## Known limits

- The app records using the camera's current movie settings. It doesn't change format or bitrate.
- If you leave the app any way other than the trash button (mode dial, PLAY, power switch) while *Allow sleep* plus *Record a clip* is on, the next time it opens it will treat that as a wake-up and record.
- Installing apps this way is unofficial. Sony-PMCA-RE is widely used and apps install through the camera's normal app system, but you do this at your own risk.

## Credits

- Sony API stubs: OpenMemories-Framework by ma1co (MIT)
- Power-off and resume handling adapted from BetterManual by obs1dium (MIT, (c) 2016 Martin Tofall)
- Gradle wrapper from BetterManual (Apache 2.0)
