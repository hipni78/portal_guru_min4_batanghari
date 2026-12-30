# MIN4 V3 — isolated audio priority integration
TEST ONLY. Application id `id.min4.bellaudiopilot`, private receivers, private test database, dummy account and fresh emulator signing key. No network/INTERNET permission, Firebase, production data, TTS, speaker, or teacher APK. Do not merge or publish.

Local evidence: `bash test-jvm.sh` — 28 ownership/controller, 22 proposed policy, 21 integrated scenarios (71 total), file-backed JVM state, simulated audio only.

Proposed priority: urgent special > normal special > routine > manual test, one active command, at most three waiting urgent events, expired/deduplicated events never replayed. Routine suppressed during urgent is consumed once. Actual sound, real FCM, audio focus, Android lifecycle/process death, device mute policy and physical-device battery/restrictions remain unverified. The 30-minute Doze alarm test and cutover test were separate candidates.

CI instrumentation: API 34 screen-on (not Doze), real AlarmManager and Android SQLite, private explicit broadcasts with signed dummy FCM-like payload, simulated start/stop/completion. First scheduled routine must be suppressed by urgent; second routine starts after urgent completes, then a new urgent preempts it. Duplicate/wrong account and old callback rejected; logout revokes. Test fails without actual receiver receipt. No connected Firebase environment or audible playback. Source and logs are test-only.
