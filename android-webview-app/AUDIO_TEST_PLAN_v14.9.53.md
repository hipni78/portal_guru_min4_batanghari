# Portal Guru MIN4 — Audio Test Plan v14.9.53-DEV

## Automatic audio tests
- Bell durations: 1, 3, and 5 seconds; repeat three times.
- Indonesian TTS: short, medium, and complete narration.
- Event-specific bell + full narration: MASUK, KEGIATAN_KEAGAMAAN, YASINAN_BERSAMA, MULAI_KBM, PERGANTIAN_JAM, ISTIRAHAT_1, SELESAI_ISTIRAHAT_1, ISTIRAHAT_2_ISOMA, SELESAI_ISOMA, BERAKHIR, UPACARA_SENIN, and PULANG.
- Sequence tests: bell then narration, narration then bell, and three queued narrations.
- Stop playback, inspect TTS/AudioContext/Indonesian voice availability, and export CSV test log.

## Native Android tests
Each event has a native test button. It sends the event to the same Android BroadcastReceiver used by scheduled alarms, plays a distinct STREAM_ALARM tone pattern, then reads the event-specific Indonesian narration using Android TextToSpeech.

## Device-only verification
These cannot be confirmed by a desktop build: background execution, locked-screen delivery, actual scheduled-time delivery, alarm restoration after reboot, Alarm/Media volume and Do Not Disturb, notification/exact-alarm permissions, and battery optimization. Record the observed result on the test phone.

## Safety and versioning
- This DEV branch is based on `pengembangan-bel-otomatis-v1`.
- APK application ID remains the DEV variant so it can coexist with the stable application.
- Stable v14.9.38 and the Portal Guru MIN4 database are not modified.
