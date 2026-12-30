# MIN4 — physical one-shot bell diagnostic (not Portal Guru)

Independent APK `id.min4.bellphysicalpilot`, minimum Android 14/API34, version 0.1-physical-test-only. Based on the verified isolated native pilot commit `7c8a5d12ba4efb18715bfaab17b42bdec6744aeb`. Never installs over the teacher app. No INTERNET, Firebase, real account/GR-08 login, production schedule, boot receiver, recurring alarms, external broadcast or cloud. No automatic download, DND/battery/volume settings changes, or forced Doze on a physical phone.

## Test owner workflow

1. Install only the candidate from a successful CI artifact; verify package and published SHA-256. This is a debug-signed diagnostic, not a release.
2. Open MIN4 Uji Bel Lokal. Check the offline Indonesian catalog. If absent, open the official installed voice-data UI manually, then check again. Do not add credentials or change the default engine automatically.
3. Allow precise alarms and notifications just for this app. Turn airplane mode on and Wi-Fi off manually; normal ringer, nonzero alarm volume, DND off. Battery saver is optional; its observed state is logged. Do not activate airplane mode if expecting important communication.
4. Confirm one local test. A signed single-use lease with a minute-aligned due time 40–99 seconds ahead, ten-second late window, and <=4 minute duration is stored in the private test SQLite DB. No repeat; no sound if cancelled, device is interactive or network available, or audio policy disallows it.
5. Lock screen and wait until 35 seconds after the displayed time before unlocking. An isolated receiver and bounded foreground service log actual alarm delivery, state, focus/tone API, offline Indonesian TTS callbacks, SQLite claim, wake/audio release and service destruction. The UI records user witness separately; do not infer acoustic audibility from callback or timer. A technical success alone is not proof of sound or natural Doze.
6. Use «Salin hasil diagnostik», restore airplane/Wi-Fi/battery/volume settings to their original values manually and paste the result in the conversation. The run is single-use per app installation, and a cancelled/failed state is not eligible for automatic replay. Uninstall this diagnostic when done; do not uninstall Portal Guru.

## CI and limitations

117 retained JVM checks plus 20 physical policy checks, and 10 synthetic installer decisions. CI builds and checks package identity/no INTERNET, then exercises the actual UI and private alarm/FGS on API34 forced-idle emulator, and a fresh pre-deadline UI cancellation that waits past the former due time. APK is uploaded only after both lanes succeed. Evidence artifact can be uploaded even after failures. The emulator is -no-audio: no fake user witness, no acoustic proof, no natural Doze/OEM, no real FCM, no production deployment. The APK must be independently tested on the owner's physical phone before considering any integration; production changes require separate approval.
