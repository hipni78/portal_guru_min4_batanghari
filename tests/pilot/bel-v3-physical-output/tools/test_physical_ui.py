"""Pure tests for the UI/catalog correlation policy; no Android claims."""
import contextlib, io, os, subprocess, tempfile, unittest, xml.etree.ElementTree as ET
from unittest.mock import patch
from pathlib import Path
from physical_ui import PKG, fresh_catalog, ready_ui, result_proof, capture_result
A='a1234567-aaaa-4aaa-aaaa-aaaaaaaaaaaa'
B='b1234567-bbbb-4bbb-bbbb-bbbbbbbbbbbb'
def ui(probe=A, count=5, pkg=PKG, text=True, duplicate=False):
    root=ET.Element('hierarchy')
    status=f'Suara Indonesia offline: SIAP ({count} pilihan)'
    fields={'package':pkg,'text':status if text else '', 'content-desc':f'{status}; probe_id={probe}'}
    ET.SubElement(root,'node',fields)
    if duplicate:ET.SubElement(root,'node',fields)
    return root
def start(probe=A,offline=1):return f'PHYSICAL_CATALOG_PROBE_STARTED probe_id={probe} offline={offline}'
def result(probe=A,count=5,offline=1,engine='com.google.android.tts',init=0):
    return f'PHYSICAL_CATALOG engine={engine} init_status={init} locale_status=1 voices=421 id_voices=9 id_offline=5 id_not_installed=0 id_candidates={count} probe_id={probe} offline={offline}'
def logs(*lines):return '\n'.join(lines)
class FreshCatalog(unittest.TestCase):
    def valid(self):return logs(start(),result())
    def test_offline_fresh(self):self.assertEqual(fresh_catalog(ui(),self.valid(),set(),1),result())
    def test_online_fresh(self):self.assertEqual(fresh_catalog(ui(),logs(start(offline=0),result(offline=0)),set(),0),result(offline=0))
    def test_stale_ui(self):self.assertIsNone(fresh_catalog(ui(),self.valid(),{A},1))
    def test_missing_log(self):self.assertIsNone(fresh_catalog(ui(),start(),set(),1))
    def test_missing_start(self):self.assertIsNone(fresh_catalog(ui(),result(),set(),1))
    def test_cross_probe(self):self.assertIsNone(fresh_catalog(ui(B),self.valid(),set(),1))
    def test_mismatched_count(self):self.assertIsNone(fresh_catalog(ui(count=4),self.valid(),set(),1))
    def test_online_cannot_prove_offline(self):self.assertIsNone(fresh_catalog(ui(),logs(start(offline=0),result(offline=0)),set(),1))
    def test_changed_network(self):self.assertIsNone(fresh_catalog(ui(),logs(start(offline=0),result()),set(),1))
    def test_wrong_engine(self):self.assertIsNone(fresh_catalog(ui(),logs(start(),result(engine='some.engine')),set(),1))
    def test_init_failed(self):self.assertIsNone(fresh_catalog(ui(),logs(start(),result(init=-1)),set(),1))
    def test_zero_candidates(self):self.assertIsNone(fresh_catalog(ui(count=0),logs(start(),result(count=0)),set(),1))
    def test_ambiguous_or_foreign(self):
        self.assertIsNone(fresh_catalog(ui(duplicate=True),self.valid(),set(),1))
        self.assertIsNone(fresh_catalog(ui(pkg='foreign'),self.valid(),set(),1))
    def test_description_only_and_bad_order(self):
        self.assertEqual(fresh_catalog(ui(text=False),self.valid(),set(),1),result())
        self.assertIsNone(fresh_catalog(ui(),logs(result(),start()),set(),1))
def terminal_ui(status='TECHNICAL_PASS',due='1798681620000',elapsed='233346',witness='NOT_RECORDED',audibility=None,pkg=PKG):
    root=ET.Element('hierarchy')
    if audibility is None:audibility='AUDIBILITY_NOT_OBSERVED' if status=='TECHNICAL_PASS' else 'TECHNICAL_NOT_PASS'
    ET.SubElement(root,'node',{'package':pkg,'text':f'Alarm tepat: diizinkan\nStatus uji: {status}\nTarget: 08:47:00 WIB\nSaksi pengguna: belum dicatat (observation={witness})'})
    ET.SubElement(root,'node',{'package':pkg,'text':f'MIN4 PHYSICAL TEST ONLY\nSDK=36\nstatus={status}\ndue_wall={due}\ndue_elapsed={elapsed}\nobservation={witness}\naudibility={audibility}'})
    return root
class ResultProof(unittest.TestCase):
    def proof(self,root,status='TECHNICAL_PASS'):return result_proof(root,status,'1798681620000','233346')
    def test_pass_actual(self):self.assertTrue(self.proof(terminal_ui()))
    def test_expiry_actual(self):self.assertTrue(self.proof(terminal_ui('FAILED'),'FAILED'))
    def test_wrong_status(self):self.assertFalse(self.proof(terminal_ui('FAILED')))
    def test_wrong_due(self):self.assertFalse(self.proof(terminal_ui(due='1798681500000')))
    def test_wrong_elapsed(self):self.assertFalse(self.proof(terminal_ui(elapsed='235000')))
    def test_user_witness_not_fake(self):self.assertFalse(self.proof(terminal_ui(witness='HEARD_BOTH')))
    def test_wrong_audibility(self):self.assertFalse(self.proof(terminal_ui(audibility='USER_HEARD_BOTH')))
    def test_foreign(self):self.assertFalse(self.proof(terminal_ui(pkg='foreign')))
    def test_duplicate(self):
        root=terminal_ui();root.append(root[0]);self.assertFalse(self.proof(root))
    def test_missing_report(self):
        root=terminal_ui();root.remove(root[1]);self.assertFalse(self.proof(root))
    def test_duplicate_fields(self):
        root=terminal_ui();root[1].set('text',root[1].get('text')+'\ndue_elapsed=0');self.assertFalse(self.proof(root))
    def simulate(self,failures,expect_success):
        original=os.getcwd()
        with tempfile.TemporaryDirectory() as directory:
            os.chdir(directory)
            try:
                out=Path('ui-result-forced.xml');out.write_text('old/stale')
                paths=[];reads=[]
                def fake_adb(*args):
                    if args[:3]==('shell','uiautomator','dump'):
                        paths.append(args[3])
                        if len(paths)<=failures:raise subprocess.CalledProcessError(1,args)
                        return 'dumped'
                    if args[:2]==('shell','cat'):
                        reads.append(args[2]);return ET.tostring(terminal_ui(),encoding='unicode')
                    return ''
                with patch('physical_ui.guard'),patch('physical_ui.adb',side_effect=fake_adb),patch('physical_ui.time.sleep'),contextlib.redirect_stdout(io.StringIO()):
                    if expect_success:
                        capture_result('TECHNICAL_PASS','1798681620000','233346',str(out))
                    else:
                        with self.assertRaises(RuntimeError):capture_result('TECHNICAL_PASS','1798681620000','233346',str(out))
                self.assertEqual(len(paths),len(set(paths)))
                if expect_success:
                    self.assertEqual(len(paths),failures+1);self.assertEqual(reads,[paths[-1]])
                    self.assertTrue(self.proof(ET.fromstring(out.read_text())))
                else:
                    self.assertEqual(len(paths),5);self.assertEqual(reads,[]);self.assertFalse(out.exists())
            finally:os.chdir(original)
    def test_retry_fresh_after_dump_crash(self):self.simulate(2,True)
    def test_missing_after_exhaustion(self):self.simulate(5,False)

if __name__=='__main__':unittest.main(verbosity=2)
