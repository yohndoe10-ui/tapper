# Yes Tapper

Say "yes" and it presses a button (e.g. **Start**) in whatever app is on screen.

- Listens offline with [Vosk](https://alphacephei.com/vosk/) (small English model, about 40 MB, downloaded once inside the app). It only recognises "yes" vs "anything else", so nothing you say is transcribed or sent anywhere.
- Presses the button through an Accessibility Service. It finds the button by its text, and can tap a fixed x,y spot as a backup.
- Runs as a foreground service with a notification (with a Stop button) while it's listening.

## Build the APK

**Option A: GitHub (no computer setup needed)**
1. Put this folder in a GitHub repository (keep the `.github` folder).
2. Every push runs **Actions → Build APK**. Open the finished run and download the **YesTapper-apk** artifact (a zip containing `app-debug.apk`).

**Option B: Android Studio**
1. Open this folder in Android Studio (Ladybug or newer) and let it sync.
2. Plug in the phone with USB debugging on and press Run, or use Build → Build APK(s).

## Install and set up on the phone (Android 15)
1. Open `app-debug.apk` and allow installing from your browser/files app when asked.
2. Open **Yes Tapper** → **Download voice model**.
3. **Open Accessibility settings** → Downloaded apps → Yes Tapper → turn on.
   If the switch is greyed out ("Restricted setting"): Settings → Apps → Yes Tapper → ⋮ (top right) → **Allow restricted settings**, then turn it on.
4. Type the button's text (default `Start`), press **GO**, allow the microphone, switch to the other app, and say "yes".

A short buzz means it pressed the button. A double buzz means it heard you but couldn't find the button (the notification says why).

## Notes
- Text matching is case-insensitive. An exact match wins; otherwise it uses the first visible element that *contains* the text (so `Start` could match `Restart`).
- If the other app draws its button as an image or game graphics (no text), use the backup x,y spot. Turn on Developer options → **Pointer location** to read the coordinates.
- "React faster" triggers on the partial result instead of waiting for you to finish the word. It's quicker but presses more often by mistake.
- The app is debug-signed for personal use. Google Play restricts apps that use Accessibility for automation.
