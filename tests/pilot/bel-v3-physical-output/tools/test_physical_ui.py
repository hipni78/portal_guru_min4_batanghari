"""Pure tests for the UI/catalog correlation policy; no Android claims."""
import unittest, xml.etree.ElementTree as ET
from physical_ui import PKG, fresh_catalog, ready_ui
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
if __name__=='__main__':unittest.main(verbosity=2)
