# SMART BELL MIN4 — Hybrid Adaptif (policy pilot, stage 1)

Isolated local planner only. No network, credentials, Firebase/Apps Script, UI, Android alarms, payload dispatch, release, or deployment. Previous physical v0.4 pilot remains frozen.

Source contract: portal index.html at blob 54509a1c35854a044d27c6e1b9494bad1de60508 on pilot and DEV. The test invokes the existing getDailyBellBaseTimeline_, computeJamStrByDay, getMaxJamForDay, isKaldikKbmActiveForDate functions with synthetic account/timetable/calendar inputs. Run: node --test tests/pilot/smart-bell-min4-policy/policy.test.cjs.

- One day in WIB; global automatic enablement and per-account/type controls. Master off/manual generates no automatic schedule; individual settings remain unchanged.
- General bells follow existing base timeline for all enabled active GTK. Ordinary contiguous JP boundaries generate targeted events on start/end/switch of teacher/class/subject; ongoing identical lessons and tendik do not receive transition events. General events take precedence at general activity times, no duplicate audio.
- Existing calendar gate suppresses regular automatic bells during holiday, exam, post-exam, or weekends. Special manual bell and exception policy have not been implemented.
- Missing/malformed snapshot, account IDs, conflicts, or policy fail closed before returning a plan. Source revision carried in output; online freshness, signatures, actual roster mapping, and calendar completeness must be verified by a future authoritative adapter. No claim of tested live cloud.
- Subsequent stage: read-only cloud snapshot audit (schedule/calendar/revisions/account roles); approved independent policy store and Wakakur authorization, manual commands, per-account/time/group configuration, cancellation and delivery dedupe; test real sync and online dispatch in isolated GR-08 only. Do not alter main/DEV/production/V47 or APK teacher deployments without explicit approval. Do not re-enable previous v0.4 monitoring automatically. No APK until agreed integration and physical checks pass.
