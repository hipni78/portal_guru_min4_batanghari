import unittest
import xml.etree.ElementTree as ET
from provision_voice import choose, ENGINE
def node(text="",clickable="false",package=ENGINE,bounds="[0,0][100,100]",scroll="false",children=""):
    return f'<node package="{package}" text="{text}" content-desc="" clickable="{clickable}" enabled="true" bounds="{bounds}" scrollable="{scroll}">{children}</node>'
def tree(*nodes): return ET.fromstring("<hierarchy>"+"".join(nodes)+"</hierarchy>")
class SafeUI(unittest.TestCase):
    def test_language(self): self.assertEqual(choose(tree(node("Indonesian (Indonesia)","true")))[0],"language")
    def test_parent(self): self.assertEqual(choose(tree(node(clickable="true",children=node("Bahasa Indonesia"))))[0],"language")
    def test_foreign(self): self.assertEqual(choose(tree(node("Indonesian","true",package="com.other")))[0],"stop_foreign_ui")
    def test_account(self): self.assertEqual(choose(tree(node("Indonesian","true"),node("Sign in")))[0],"stop_account_ui")
    def test_ambiguous(self): self.assertEqual(choose(tree(node("Indonesian","true"),node("Bahasa Indonesia","true",bounds="[100,100][200,200]")))[0],"stop_ambiguous_language")
    def test_scroll(self): self.assertEqual(choose(tree(node(scroll="true")))[0],"scroll")
    def test_download_context(self): self.assertEqual(choose(tree(node("Indonesian"),node("Download","true")),True)[0],"download")
    def test_missing_context(self): self.assertEqual(choose(tree(node("Download","true")),True)[0],"stop_indonesian_context_missing")
    def test_ambiguous_download(self): self.assertEqual(choose(tree(node("Indonesian"),node("Download","true"),node("Install","true",bounds="[100,100][200,200]")),True)[0],"stop_ambiguous_download")
    def test_unlabeled_controls(self): self.assertEqual(choose(tree(node("Indonesian"),node("Continue","true")),True)[0],"wait_no_explicit_download")
if __name__=="__main__": unittest.main(verbosity=2)
