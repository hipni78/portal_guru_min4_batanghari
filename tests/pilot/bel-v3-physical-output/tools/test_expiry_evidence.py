"""Synthetic parser/negative-case tests; not Android execution evidence."""
import unittest
from expiry_evidence import PKG, validate_state, validate_log

DUE = 563567
WALL = 1798662180000
PACKAGE = f"Packages:\n  Package [{PKG}] (abc):\n    User 0: installed=true hidden=false stopped={{}} enabled=0\n"
ALARM_HEADER = "Current Alarm Manager state:\n  Settings:\n"
ALARM = f"    ELAPSED_WAKEUP #3: Alarm{{baec77a type 2 origWhen {DUE} whenElapsed {DUE} {PKG}}}\n"
OTHER = "    ELAPSED_WAKEUP #4: Alarm{123abc type 2 origWhen 100 whenElapsed 100 android}\n"
PS = "NAME\ninit\nsystem_server\n"
REGISTERED = f"PHYSICAL_ALARM_REGISTERED api=36 method=ELAPSED_REALTIME_WAKEUP exact_allowed=1 pending_intent_present=1 due_elapsed={DUE} now_elapsed=475756 lead_ms=87811"
ARM = f"PHYSICAL_ARMED pid=6638 due_wall={WALL} lead_ms=87802 durable_claims=0"
BASE = "\n".join((REGISTERED, ARM))
EXPIRY = f"PHYSICAL_UNDELIVERED_EXPIRED reason=DELIVERY_NOT_COMMITTED now_elapsed={DUE+35000} due_elapsed={DUE}"
REVOKE = "PHYSICAL_EXPIRY_GATE_REVOKED=1"
TERMINAL = "\n".join((BASE, EXPIRY, REVOKE))


class ExpiryEvidence(unittest.TestCase):
    def state(self, phase, package=None, alarm=None, ps=None, due=DUE):
        stopped = phase in ("stopped", "past_due_stopped")
        return validate_state(
            phase, PACKAGE.format("true" if stopped else "false") if package is None else package,
            ALARM_HEADER + OTHER + (ALARM if phase == "armed" else "") if alarm is None else alarm,
            PS + ("" if stopped else PKG + "\n") if ps is None else ps, due)

    def test_all_phases(self):
        for phase in ("armed", "stopped", "past_due_stopped", "reopened", "final"):
            self.assertIn("PHYSICAL_EXPIRY_OS_STATE", self.state(phase))

    def test_expected_alarm_due(self):
        with self.assertRaises(ValueError):
            self.state("armed", due=DUE+1)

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
