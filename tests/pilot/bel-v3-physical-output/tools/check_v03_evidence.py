#!/usr/bin/env python3
"""Check raw actual native latency markers or persisted test archive, never grep command text."""
import re, sqlite3, sys
from pathlib import Path

def one(lines, pattern):
    found=[re.fullmatch(pattern,x) for x in lines]
    out=[m for m in found if m]
    assert len(out)==1,(pattern,len(out))
    return tuple(map(int,out[0].groups()))

def timing(path):
    lines=Path(path).read_text(encoding="utf-8").splitlines()
    due,request,delay=one(lines,r"PHYSICAL_TIMING_RECEIVER due_elapsed=(\d+) request_elapsed=(\d+) due_to_request_ms=(-?\d+)")
    rq,entry,fg,entry_ms,fg_ms,total=one(lines,r"PHYSICAL_TIMING_FGS request_elapsed=(\d+) service_entry_elapsed=(\d+) foreground_elapsed=(\d+) request_to_entry_ms=(-?\d+) request_to_foreground_ms=(-?\d+) due_to_foreground_ms=(-?\d+)")
    check,=one(lines,r"PHYSICAL_TIMING_PRECHECK screen_off=1 offline=1 audio_allowed=1 elapsed=(\d+)")
    assert due<=request==rq<=entry<=fg<=check
    assert (delay,entry_ms,fg_ms,total)==(request-due,entry-request,fg-request,fg-due)
    print(f"PHYSICAL_TIMING_VERIFIED due_to_request_ms={delay} request_to_entry_ms={entry_ms} request_to_foreground_ms={fg_ms} due_to_foreground_ms={total}")

def archive(path, repeated=False):
    db=sqlite3.connect("file:"+path+"?mode=ro",uri=True)
    rows=db.execute("select session,status,observation from archive").fetchall()
    assert len(rows)==1 and rows[0][1:]==("TECHNICAL_PASS",""),rows
    current=db.execute("select count(*) from run").fetchone()
    assert current==((1,) if repeated else (0,)),current
    session=rows[0][0]
    markers=[x[0] for x in db.execute("select marker from event where session=? order by id",(session,))]
    assert sum(x.startswith("PASS_PHYSICAL_TECHNICAL") for x in markers)==1
    assert markers[-1]=="PHYSICAL_USER_RETEST_ARCHIVED gate_revoked=1 alarm_ledger_empty=1"
    assert any(x.startswith("PHYSICAL_SQLITE routine_claims=1 special_claims=0") for x in markers)
    if repeated:
        fresh=db.execute("select session,status,observation from run").fetchone()
        assert fresh[0]!=session and fresh[1:]==("TECHNICAL_PASS",""),fresh
        fresh_markers=[x[0] for x in db.execute("select marker from event where session=? order by id",(fresh[0],))]
        assert sum(x.startswith("PASS_PHYSICAL_TECHNICAL") for x in fresh_markers)==1
        assert any(x.startswith("PHYSICAL_SQLITE routine_claims=1 special_claims=0") for x in fresh_markers)
        assert sum(x.startswith("PHYSICAL_ARMED ") and x.endswith("durable_claims=0") for x in fresh_markers)==1
        assert db.execute("select count(*) from event where marker='PASS_PHYSICAL_MANUAL_OUTPUT'").fetchone()==(1,)
        print("PHYSICAL_RETEST_SQLITE_VERIFIED prior_pass=1 new_pass=1 distinct_sessions=1 archive_count=1 old_claim=1 new_claim=1 manual_pass=1 witness=NOT_RECORDED")
    else:
        print("PHYSICAL_ARCHIVE_SQLITE_VERIFIED prior_pass=1 prior_witness=NOT_RECORDED active_run=0 old_claim=1 archive_count=1")
    db.close()

if __name__=="__main__":
    {"timing":timing,"archive":archive,"retest":lambda path:archive(path,True)}[sys.argv[1]](sys.argv[2])
