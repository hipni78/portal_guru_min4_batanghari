"""Strict parsers for the *disposable emulator* controlled force-stop lane.
No device actions here; all inputs are actual adb snapshots/logs. A parse
failure is a blocker, never synthetic success.
"""
import argparse
import re
from pathlib import Path

PKG = "id.min4.bellphysicalpilot"
PKG_RE = re.escape(PKG)
PHASES = {
    "armed": (False, 1, True),
    "stopped": (True, 0, False),
    "past_due_stopped": (True, 0, False),
    "reopened": (False, 0, True),
    "final": (False, 0, True),
}


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def package_stopped(dump):
    # dumpsys package also reports a "User 0:" inside the top-level Queries
    # section (actual API34 and API36 run 52853430796). It is NOT a package
    # state row. Scope to exactly one package inside the Packages: section.
    lines = dump.splitlines()
    sections = [i for i, line in enumerate(lines) if line == "Packages:"]
    require(len(sections) == 1, "ambiguous_or_missing_packages_section")
    start = sections[0] + 1
    end = next((i for i in range(start, len(lines))
                if lines[i].strip() and not lines[i][0].isspace()), len(lines))
    section = lines[start:end]
    package_headers = [i for i, line in enumerate(section)
                       if re.fullmatch(r"  Package \[" + PKG_RE + r"\] \([^)]+\):[ \t]*", line)]
    require(len(package_headers) == 1, "ambiguous_or_missing_pilot_package")
    pkg_start = package_headers[0] + 1
    pkg_end = next((i for i in range(pkg_start, len(section))
                    if section[i].strip() and not section[i].startswith("    ")), len(section))
    # Require a direct (four-space) user-state row within that package,
    # not a child query, another package, or a foreign top-level section.
    rows = [line for line in section[pkg_start:pkg_end]
            if re.fullmatch(r"    User 0:[^\r\n]*", line)]
    require(len(rows) == 1, "ambiguous_or_missing_user0")
    row = rows[0]
    installed = re.findall(r"\binstalled=(true|false)(?:\s|$)", row)
    require(installed == ["true"], "pilot_not_installed_or_ambiguous")
    flags = re.findall(r"\bstopped=(true|false)(?:\s|$)", row)
    require(len(flags) == 1, "stopped_flag_missing_or_ambiguous")
    return flags[0] == "true"

def pilot_alarms(dump):
    require(re.search(r"(?m)^Current Alarm Manager state:\s*$", dump),
            "alarm_manager_dump_missing")
    # API34/36 run 52912990001: setAlarmClock prints the numbered
    # pending RTC_WAKEUP row AND a "Next wake from idle" reference to
    # the exact same Alarm object. Count only numbered rows, but verify
    # the reference by object id AND both deadlines; never ignore an
    # orphan, conflicting, duplicate or unfamiliar pilot Alarm row.
    body = (r"Alarm\{([0-9a-f]+) type 0 origWhen (\d+) whenElapsed (\d+) "
            + PKG_RE + r"\}")
    numbered = []
    references = []
    for line in dump.splitlines():
        if not re.search(r"Alarm\{[^}]*\b" + PKG_RE + r"(?:\s|\})", line):
            continue
        match = re.fullmatch(r"\s*RTC_WAKEUP #\d+: " + body + r"\s*", line)
        if match:
            numbered.append((match[1], int(match[2]), int(match[3])))
            continue
        match = re.fullmatch(r"  Next wake from idle: " + body + r"\s*", line)
        require(match is not None, "unexpected_pilot_alarm_row")
        references.append((match[1], int(match[2]), int(match[3])))
    require(len(references) <= 1, "duplicate_pilot_idle_reference")
    require(len({row[0] for row in numbered}) == len(numbered),
            "duplicate_pilot_alarm_object")
    for reference in references:
        require(numbered.count(reference) == 1, "unmatched_pilot_idle_reference")
    return [(wall, elapsed) for _, wall, elapsed in numbered]


def pilot_processes(dump):
    lines = [line.strip() for line in dump.splitlines() if line.strip()]
    require(lines and lines[0] == "NAME" and "system_server" in lines,
            "process_snapshot_invalid")
    return [line for line in lines[1:] if line == PKG or line.startswith(PKG + ":")]


def validate_state(phase, package, alarms, processes, due_elapsed, due_wall):
    stopped, expected_alarm_count, main_running = PHASES[phase]
    actual_stopped = package_stopped(package)
    rows = pilot_alarms(alarms)
    names = pilot_processes(processes)
    require(actual_stopped == stopped, "unexpected_stopped_state")
    require(len(rows) == expected_alarm_count, "unexpected_pending_alarm_count")
    if expected_alarm_count:
        require(rows[0][0] == due_wall and abs(rows[0][1]-due_elapsed) <= 2000, "alarm_deadline_mismatch")
    require(names == ([PKG] if main_running else []), "unexpected_pilot_processes")
    return (f"PHYSICAL_EXPIRY_OS_STATE phase={phase} stopped={int(stopped)} "
            f"pending_alarms={len(rows)} main_running={int(main_running)} bg_running=0")


# Match only raw app logcat records, not shell commands or grep output.
FORBIDDEN = re.compile(
    r"^(?:PHYSICAL_RECEIVER_|PHYSICAL_ALARM_RECEIVED|PHYSICAL_FGS_|"
    r"PHYSICAL_WAKE_ACQUIRED|PHYSICAL_DURABLE_CLAIM|PHYSICAL_NATIVE|"
    r"PHYSICAL_SQLITE|PHYSICAL_TERMINAL|PHYSICAL_SERVICE_DESTROYED|"
    r"PASS_PHYSICAL_TECHNICAL|PHYSICAL_USER_CANCEL|PHYSICAL_CANCEL_GATE_REVOKED|"
    r"PHYSICAL_ARM_FAILED|PHYSICAL_BLOCKED|PHYSICAL_INCOMPLETE|PHYSICAL_TECHNICAL_NOT_PASS)"
)


def validate_log(phase, log, api, due_wall, due_elapsed):
    lines = log.splitlines()
    require(not any(FORBIDDEN.match(x) for x in lines), "unexpected_delivery_output_or_cancel")
    arms = [(i, line) for i, line in enumerate(lines) if line.startswith("PHYSICAL_ARMED ")]
    regs = [(i, line) for i, line in enumerate(lines) if line.startswith("PHYSICAL_ALARM_REGISTERED ")]
    require(len(arms) == len(regs) == 1, "lost_or_duplicate_arm_or_registration")
    require(re.fullmatch(r"PHYSICAL_ARMED pid=\d+ due_wall=" + str(due_wall)
                         + r" lead_ms=[1-9]\d* durable_claims=0", arms[0][1]),
            "armed_evidence_mismatch")
    require(re.fullmatch(r"PHYSICAL_ALARM_REGISTERED api=" + str(api)
                         + r" method=ALARM_CLOCK_RTC_WAKEUP exact_allowed=1 pending_intent_present=1 due_elapsed="
                         + str(due_elapsed) + r" now_elapsed=\d+ lead_ms=[1-9]\d*", regs[0][1]),
            "registration_evidence_mismatch")
    clock = [(i,line) for i,line in enumerate(lines) if line.startswith("PHYSICAL_ALARM_CLOCK_INFO ")]
    require(len(clock)==1 and re.fullmatch(r"PHYSICAL_ALARM_CLOCK_INFO due_wall="+str(due_wall)+r" next_clock_matches=[01]", clock[0][1]),"alarm_clock_info_mismatch")
    require(regs[0][0] < clock[0][0] < arms[0][0], "registration_order_invalid")
    expired = [(i, line) for i, line in enumerate(lines)
               if line.startswith("PHYSICAL_UNDELIVERED_EXPIRED")]
    revoked = [(i, line) for i, line in enumerate(lines)
               if line.startswith("PHYSICAL_EXPIRY_GATE_REVOKED")]
    if phase == "before_reopen":
        require(not expired and not revoked, "expiry_before_explicit_reopen")
    else:
        require(len(expired) == len(revoked) == 1, "missing_or_duplicate_expiry_revoke")
        e = re.fullmatch(r"PHYSICAL_UNDELIVERED_EXPIRED reason=DELIVERY_NOT_COMMITTED now_elapsed=(\d+) due_elapsed=(\d+)",
                         expired[0][1])
        require(e and int(e[2]) == due_elapsed and int(e[1]) - due_elapsed >= 35000,
                "expiry_monotonic_deadline_invalid")
        require(revoked[0][1] == "PHYSICAL_EXPIRY_GATE_REVOKED=1", "expiry_revoke_not_proven")
        require(arms[0][0] < expired[0][0] < revoked[0][0], "expiry_order_invalid")
    return f"PHYSICAL_EXPIRY_LOG_CHECK phase={phase} delivery_output_claim=0"


def read(path):
    return Path(path).read_text(encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="kind", required=True)
    state = sub.add_parser("state")
    state.add_argument("phase", choices=PHASES)
    state.add_argument("due_elapsed", type=int)
    state.add_argument("due_wall", type=int)
    state.add_argument("package")
    state.add_argument("alarms")
    state.add_argument("processes")
    log = sub.add_parser("log")
    log.add_argument("phase", choices=("before_reopen", "after_reopen", "final"))
    log.add_argument("api", type=int, choices=(34, 36))
    log.add_argument("due_wall", type=int)
    log.add_argument("due_elapsed", type=int)
    log.add_argument("file")
    args = parser.parse_args()
    try:
        if args.kind == "state":
            print(validate_state(args.phase, read(args.package), read(args.alarms),
                                 read(args.processes), args.due_elapsed, args.due_wall))
        else:
            print(validate_log(args.phase, read(args.file), args.api, args.due_wall, args.due_elapsed))
    except (ValueError, OSError) as exc:
        parser.exit(1, f"PHYSICAL_EXPIRY_EVIDENCE_BLOCKER {exc}\n")


if __name__ == "__main__":
    main()
