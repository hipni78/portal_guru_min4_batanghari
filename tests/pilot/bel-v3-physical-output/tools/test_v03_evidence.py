import contextlib,io,os,sqlite3,tempfile,unittest
from check_v03_evidence import timing, archive
GOOD="""PHYSICAL_TIMING_RECEIVER due_elapsed=100 request_elapsed=120 due_to_request_ms=20
PHYSICAL_TIMING_FGS request_elapsed=120 service_entry_elapsed=125 foreground_elapsed=130 request_to_entry_ms=5 request_to_foreground_ms=10 due_to_foreground_ms=30
PHYSICAL_TIMING_PRECHECK screen_off=1 offline=1 audio_allowed=1 elapsed=131
"""
class Evidence(unittest.TestCase):
    def run_timing(self,raw):
        with tempfile.NamedTemporaryFile(mode='w',delete=False) as f:
            f.write(raw); name=f.name
        try:
            with contextlib.redirect_stdout(io.StringIO()):timing(name)
        finally:os.unlink(name)
    def test_actual_timing(self):self.run_timing(GOOD)
    def test_missing(self):
        with self.assertRaises(AssertionError):self.run_timing(GOOD.splitlines()[0])
    def test_wrong_difference(self):
        with self.assertRaises(AssertionError):self.run_timing(GOOD.replace('due_to_foreground_ms=30','due_to_foreground_ms=31'))
    def test_mismatched_request(self):
        with self.assertRaises(AssertionError):self.run_timing(GOOD.replace('FGS request_elapsed=120','FGS request_elapsed=121'))
    def test_reversed(self):
        with self.assertRaises(AssertionError):self.run_timing(GOOD.replace('service_entry_elapsed=125','service_entry_elapsed=119'))
    def test_duplicate(self):
        with self.assertRaises(AssertionError):self.run_timing(GOOD+GOOD)
    def test_command_not_evidence(self):
        with self.assertRaises(AssertionError):self.run_timing('grep "'+GOOD.replace('\n',' ')+'"')
    def test_precheck_failure(self):
        with self.assertRaises(AssertionError):self.run_timing(GOOD.replace('screen_off=1','screen_off=0'))
    def archive_check(self,current=False,witness='',claim=1):
        with tempfile.TemporaryDirectory() as d:
            p=os.path.join(d,'archive.db')
            with sqlite3.connect(p) as db:
                db.executescript('create table archive(session,status,observation);create table run(session);create table event(id,session,marker);')
                db.execute('insert into archive values(?,?,?)',('old','TECHNICAL_PASS',witness))
                if current:db.execute("insert into run values('new')")
                db.executemany('insert into event values(?,?,?)',[(1,'old',f'PHYSICAL_SQLITE routine_claims={claim} special_claims=0 owner_before_revoke=V3'),(2,'old','PASS_PHYSICAL_TECHNICAL (no acoustic measurement)'),(3,'old','PHYSICAL_USER_RETEST_ARCHIVED gate_revoked=1 alarm_ledger_empty=1')])
            with contextlib.redirect_stdout(io.StringIO()):archive(p)
    def test_archive(self):self.archive_check()
    def test_archive_active(self):
        with self.assertRaises(AssertionError):self.archive_check(current=True)
    def test_archive_witness(self):
        with self.assertRaises(AssertionError):self.archive_check(witness='HEARD_BOTH')
    def test_archive_claim(self):
        with self.assertRaises(AssertionError):self.archive_check(claim=0)
if __name__=='__main__':unittest.main()
