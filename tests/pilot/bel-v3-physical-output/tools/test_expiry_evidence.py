"""Synthetic parser/negative-case tests; not Android execution evidence."""
import unittest
from expiry_evidence import PKG, pilot_alarms, validate_state, validate_log

DUE = 563567
WALL = 1798662180000
PACKAGE = f"Packages:\n  Package [{PKG}] (abc):\n    User 0: installed=true hidden=false stopped={{}} enabled=0\n"
ALARM_HEADER = "Current Alarm Manager state:\n  Settings:\n"
ALARM = f"    RTC_WAKEUP #3: Alarm{{baec77a type 0 origWhen {WALL} whenElapsed {DUE} {PKG}}}\n"
OTHER = "    ELAPSED_WAKEUP #4: Alarm{123abc type 2 origWhen 100 whenElapsed 100 android}\n"
PS = "NAME\ninit\nsystem_server\n"
REGISTERED = f"PHYSICAL_ALARM_REGISTERED api=36 method=ALARM_CLOCK_RTC_WAKEUP exact_allowed=1 pending_intent_present=1 due_elapsed={DUE} now_elapsed=475756 lead_ms=87811"
ARM = f"PHYSICAL_ARMED pid=6638 due_wall={WALL} lead_ms=87802 durable_claims=0"
CLOCK = f"PHYSICAL_ALARM_CLOCK_INFO due_wall={WALL} next_clock_matches=1"
BASE = "\n".join((REGISTERED, CLOCK, ARM))
EXPIRY = f"PHYSICAL_UNDELIVERED_EXPIRED reason=DELIVERY_NOT_COMMITTED now_elapsed={DUE+35000} due_elapsed={DUE}"
REVOKE = "PHYSICAL_EXPIRY_GATE_REVOKED=1"
TERMINAL = "\n".join((BASE, EXPIRY, REVOKE))


class ExpiryEvidence(unittest.TestCase):
    def state(self, phase, package=None, alarm=None, ps=None, due=DUE, wall=WALL):
        stopped = phase in ("stopped", "past_due_stopped")
        return validate_state(
            phase, PACKAGE.format("true" if stopped else "false") if package is None else package,
            ALARM_HEADER + OTHER + (ALARM if phase == "armed" else "") if alarm is None else alarm,
            PS + ("" if stopped else PKG + "\n") if ps is None else ps, due, wall)

    def test_all_phases(self):
        for phase in ("armed", "stopped", "past_due_stopped", "reopened", "final"):
            self.assertIn("PHYSICAL_EXPIRY_OS_STATE", self.state(phase))

    def test_expected_alarm_due(self):
        with self.assertRaises(ValueError):
            self.state("armed", due=DUE+2001)

    def test_wrong_wall_clock(self):
        with self.assertRaises(ValueError):
            self.state("armed", wall=WALL+1)

    def test_elapsed_alarm_not_accepted_as_clock(self):
        with self.assertRaises(ValueError):
            self.state("armed", alarm=ALARM_HEADER+ALARM.replace("RTC_WAKEUP","ELAPSED_WAKEUP").replace("type 0","type 2"))

    def test_missing_clock_info(self):
        with self.assertRaises(ValueError):
            self.log("final", TERMINAL.replace(CLOCK+"\n",""))

    def test_no_alarm_after_stop(self):
        with self.assertRaises(ValueError):
            self.state("stopped", alarm=ALARM_HEADER+ALARM)

    def test_no_alarm_after_reopen(self):
        with self.assertRaises(ValueError):
            self.state("reopened", alarm=ALARM_HEADER+ALARM)

    def test_absence_requires_dump(self):
        with self.assertRaises(ValueError):
            self.state("stopped", alarm="")

    def test_ambiguous_alarm_row(self):
        with self.assertRaises(ValueError):
            self.state("stopped", alarm=ALARM_HEADER+f"  Alarm{{bad {PKG}}}")

    def test_actual_run_52912990001_idle_reference(self):
        # Reduced real rows from the forced-idle lane, one each per API.
        for alarm_id, wall, elapsed in (("bc7a18f", 1798698480000, 1305896),
                                        ("1045dbc", 1798697400000, 239331)):
            body = f"Alarm{{{alarm_id} type 0 origWhen {wall} whenElapsed {elapsed} {PKG}}}"
            with self.subTest(alarm_id=alarm_id):
                dump = ALARM_HEADER + f"    RTC_WAKEUP #6: {body}\n  Next wake from idle: {body}\n"
                self.assertEqual(pilot_alarms(dump), [(wall, elapsed)])
                self.assertIn("pending_alarms=1", self.state("armed", alarm=dump, due=elapsed, wall=wall))

    def test_orphan_idle_reference_is_not_absence(self):
        ref = ALARM.replace("    RTC_WAKEUP #3:", "  Next wake from idle:")
        with self.assertRaises(ValueError):
            self.state("stopped", alarm=ALARM_HEADER+ref)

    def test_conflicting_idle_reference_rejected(self):
        ref = ALARM.replace("    RTC_WAKEUP #3:", "  Next wake from idle:")
        for wrong in (ref.replace("baec77a", "a1234"), ref.replace(str(WALL), str(WALL+1)),
                      ref.replace(str(DUE), str(DUE+1))):
            with self.subTest(wrong=wrong), self.assertRaises(ValueError):
                self.state("armed", alarm=ALARM_HEADER+ALARM+wrong)

    def test_duplicate_idle_reference_rejected(self):
        ref = ALARM.replace("    RTC_WAKEUP #3:", "  Next wake from idle:")
        with self.assertRaises(ValueError):
            self.state("armed", alarm=ALARM_HEADER+ALARM+ref+ref)

    def test_two_numbered_alarms_not_deduplicated(self):
        ref = ALARM.replace("    RTC_WAKEUP #3:", "  Next wake from idle:")
        for second in (ALARM.replace("#3", "#4"), ALARM.replace("#3", "#4").replace("baec77a", "a1234")):
            with self.subTest(second=second), self.assertRaises(ValueError):
                self.state("armed", alarm=ALARM_HEADER+ALARM+second+ref)

    def test_unrecognized_reference_rejected(self):
        ref = ALARM.replace("    RTC_WAKEUP #3:", "  Unknown summary:")
        with self.assertRaises(ValueError):
            self.state("armed", alarm=ALARM_HEADER+ALARM+ref)

    def test_stop_state(self):
        with self.assertRaises(ValueError):
            self.state("stopped", package=PACKAGE.format("false"))

    def test_reopen_state(self):
        with self.assertRaises(ValueError):
            self.state("reopened", package=PACKAGE.format("true"))

    def test_foreign_package(self):
        with self.assertRaises(ValueError):
            self.state("stopped", package=PACKAGE.format("true").replace(PKG, "foreign"))

    def test_ambiguous_user(self):
        with self.assertRaises(ValueError):
            self.state("stopped", package=PACKAGE.format("true")+"    User 0: installed=true stopped=true\n")

    # Reduced, redacted shapes observed in the real API34/36 artifact dumps:
    # the second User 0 under Queries is a visibility relationship, not state.
    def test_api34_dump_queries_user_zero(self):
        pkg = (f"Activity Resolver Table:\n\nPackages:\n  Package [{PKG}] (abc):\n"
               "    appId=10192\n    User 0: ceDataInode=1 installed=true hidden=false "
               "suspended=false distractionFlags=0 stopped=false notLaunched=false enabled=0 "
               "instant=false virtual=false\n"
               "\nQueries:\n  queryable via interaction:\n    User 0:\n"
               f"      com.android.settings:\n        {PKG}\n")
        self.assertIn("stopped=0", self.state("armed", package=pkg))

    def test_api36_dump_queries_user_zero(self):
        pkg = (f"Packages:\n  Package [{PKG}] (abc):\n"
               "    User 0: ceDataInode=1 deDataInode=2 installed=true hidden=false "
               "suspended=false distractionFlags=0 stopped=false notLaunched=false enabled=0 "
               "instant=false virtual=false quarantined=false\n"
               "Queries:\n  queryable via interaction:\n    User 0:\n"
               f"      com.android.systemui:\n        {PKG}\n")
        self.assertIn("stopped=0", self.state("armed", package=pkg))
        # Synthetic stopped-state variant; not a claim of actual force-stop.
        self.assertIn("stopped=1", self.state("stopped", package=pkg.replace("stopped=false", "stopped=true")))

    def test_query_cannot_override_actual_state(self):
        pkg = PACKAGE.format("false") + "Queries:\n    User 0: installed=true stopped=true\n"
        with self.assertRaises(ValueError):
            self.state("stopped", package=pkg)

    def test_query_only_cannot_supply_missing_state(self):
        pkg = f"Packages:\n  Package [{PKG}] (abc):\n    appId=1\nQueries:\n    User 0: installed=true stopped=true\n"
        with self.assertRaises(ValueError):
            self.state("stopped", package=pkg)

    def test_other_package_cannot_supply_missing_state(self):
        pkg = f"Packages:\n  Package [{PKG}] (abc):\n    appId=1\n  Package [foreign] (abc):\n    User 0: installed=true stopped=true\n"
        with self.assertRaises(ValueError):
            self.state("stopped", package=pkg)

    def test_duplicate_target_package_rejected(self):
        pkg = PACKAGE.format("true") + PACKAGE.format("true").split("\n", 1)[1]
        with self.assertRaises(ValueError):
            self.state("stopped", package=pkg)

    def test_packages_section_required_and_unique(self):
        for pkg in (PACKAGE.format("true").replace("Packages:", "Queries:"),
                    PACKAGE.format("true") + PACKAGE.format("true")):
            with self.subTest(pkg=pkg), self.assertRaises(ValueError):
                self.state("stopped", package=pkg)

    def test_nested_user_not_direct_state(self):
        pkg = PACKAGE.format("true").replace("    User 0:", "      User 0:")
        with self.assertRaises(ValueError):
            self.state("stopped", package=pkg)

    def test_duplicate_installed_flag_rejected(self):
        pkg = PACKAGE.format("true").replace("installed=true", "installed=true installed=false")
        with self.assertRaises(ValueError):
            self.state("stopped", package=pkg)

    def test_duplicate_stopped_flag_rejected(self):
        pkg = PACKAGE.format("true").replace("stopped=true", "stopped=true stopped=false")
        with self.assertRaises(ValueError):
            self.state("stopped", package=pkg)

    def test_running_after_stop(self):
        with self.assertRaises(ValueError):
            self.state("stopped", ps=PS+PKG+"\n")

    def test_background_after_reopen(self):
        with self.assertRaises(ValueError):
            self.state("reopened", ps=PS+PKG+"\n"+PKG+":bell_bg\n")

    def test_missing_process_snapshot(self):
        with self.assertRaises(ValueError):
            self.state("stopped", ps="NAME\n")

    def log(self, phase, log):
        return validate_log(phase, log, 36, WALL, DUE)

    def test_before_reopen(self):
        self.assertIn("delivery_output_claim=0", self.log("before_reopen", BASE))

    def test_terminal(self):
        self.assertIn("delivery_output_claim=0", self.log("after_reopen", TERMINAL))
        self.assertIn("delivery_output_claim=0", self.log("final", TERMINAL))

    def test_forbidden_markers(self):
        for marker in ("PHYSICAL_RECEIVER_ENTRY pid=2", "PHYSICAL_RECEIVER_REJECTED reason=STALE",
                       "PHYSICAL_ALARM_RECEIVED pid=2", "PHYSICAL_FGS_STARTED", "PHYSICAL_DURABLE_CLAIM action=START",
                       "PHYSICAL_NATIVE 1 ANDROID_TONE_ACCEPTED", "PHYSICAL_USER_CANCEL",
                       "PHYSICAL_NATIVE_CALLBACKS", "PASS_PHYSICAL_TECHNICAL"):
            with self.subTest(marker=marker), self.assertRaises(ValueError):
                self.log("final", TERMINAL+"\n"+marker)

    def test_early_expiry(self):
        with self.assertRaises(ValueError):
            self.log("before_reopen", TERMINAL)
        with self.assertRaises(ValueError):
            self.log("final", TERMINAL.replace(str(DUE+35000), str(DUE+34999)))

    def test_wrong_reason(self):
        with self.assertRaises(ValueError):
            self.log("final", TERMINAL.replace("DELIVERY_NOT_COMMITTED", "CLOCK_BOOT_OR_LEGACY_UNKNOWN"))

    def test_wrong_order_or_missing_revoke(self):
        for log in (BASE+"\n"+REVOKE+"\n"+EXPIRY, BASE+"\n"+EXPIRY,
                    TERMINAL.replace(REVOKE, "PHYSICAL_EXPIRY_GATE_REVOKED=0")):
            with self.assertRaises(ValueError):
                self.log("final", log)

    def test_stale_or_lost_logs(self):
        for log in (EXPIRY+"\n"+REVOKE, TERMINAL+"\n"+ARM, TERMINAL.replace(str(WALL), str(WALL+1))):
            with self.assertRaises(ValueError):
                self.log("final", log)


if __name__ == "__main__":
    unittest.main(verbosity=2)
