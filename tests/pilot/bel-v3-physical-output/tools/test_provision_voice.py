import unittest
import xml.etree.ElementTree as ET
from provision_voice import choose, ENGINE
def node(text="",clickable="false",package=ENGINE,bounds="[0,0][100,100]",scroll="false",children="",desc=""):
    return f'<node package="{package}" text="{text}" content-desc="{desc}" clickable="{clickable}" enabled="true" bounds="{bounds}" scrollable="{scroll}">{children}</node>'
def tree(*nodes): return ET.fromstring("<hierarchy>"+"".join(nodes)+"</hierarchy>")
class SafeUI(unittest.TestCase):
    def test_language(self): self.assertEqual(choose(tree(node("Indonesian (Indonesia)","true")))[0],"language")
    def test_parent(self): self.assertEqual(choose(tree(node(clickable="true",children=node("Bahasa Indonesia"))))[0],"language")
    def test_foreign(self): self.assertEqual(choose(tree(node("Indonesian","true",package="com.other")))[0],"stop_foreign_ui")
    def test_account(self): self.assertEqual(choose(tree(node("Indonesian","true"),node("Sign in")))[0],"stop_account_ui")
    def test_ambiguous(self): self.assertEqual(choose(tree(node("Indonesian","true"),node("Bahasa Indonesia","true",bounds="[100,100][200,200]")))[0],"stop_ambiguous_language")
    def test_scroll(self): self.assertEqual(choose(tree(node(scroll="true")))[0],"scroll")
    def test_download_context(self): self.assertEqual(choose(tree(node("Indonesian (Indonesia) voices"),node("Download","true")),True)[0],"download")
    def test_missing_context(self): self.assertEqual(choose(tree(node("Download","true")),True)[0],"stop_indonesian_context_missing")
    def test_ambiguous_download(self): self.assertEqual(choose(tree(node("Indonesian (Indonesia) voices"),node("Download","true"),node("Install","true",bounds="[100,100][200,200]")),True)[0],"stop_ambiguous_download")
    def test_unlabeled_controls(self): self.assertEqual(choose(tree(node("Indonesian (Indonesia) voices"),node("Continue","true")),True)[0],"wait_no_explicit_download")
    def test_observed_detail_and_download(self):
        actual=tree(node("Indonesian (Indonesia) voices"),node("Download (~4.9 MB)","true",desc="Download voice pack"))
        self.assertEqual(choose(actual,True), ("download",(0,0,100,100)))
    def test_voice_pack_content_description(self):
        self.assertEqual(choose(tree(node("Indonesian (Indonesia) voices"),node(clickable="true",desc="Download voice pack")),True)[0],"download")
    def test_sized_child_same_parent(self):
        self.assertEqual(choose(tree(node("Indonesian (Indonesia) voices"),node(clickable="true",desc="Download voice pack",children=node("Download (~4.9 MB)"))),True)[0],"download")
    def test_wrong_language_detail(self):
        self.assertEqual(choose(tree(node("English (India) voices"),node("Download (~4.9 MB)","true")),True)[0],"stop_indonesian_context_missing")
    def test_language_list_not_detail(self):
        self.assertEqual(choose(tree(node("Indonesian (Indonesia)"),node("Download voice pack","true")),True)[0],"stop_indonesian_context_missing")
    def test_ambiguous_detail(self):
        self.assertEqual(choose(tree(node("Indonesian (Indonesia) voices"),node("English (India) voices"),node("Download voice pack","true")),True)[0],"stop_ambiguous_voice_context")
    def test_other_action_not_download(self):
        self.assertEqual(choose(tree(node("Indonesian (Indonesia) voices"),node("Delete voice pack","true")),True)[0],"wait_no_explicit_download")
    def test_foreign_overlay_on_detail(self):
        self.assertEqual(choose(tree(node("Indonesian (Indonesia) voices"),node("Download voice pack","true"),node("Sign in",package="com.other")),True)[0],"stop_foreign_ui")
    def test_sized_download_not_unbounded_text(self):
        self.assertEqual(choose(tree(node("Indonesian (Indonesia) voices"),node("Download all voices (~4.9 MB)","true")),True)[0],"wait_no_explicit_download")
    def test_unselected_detail_cannot_download(self):
        self.assertEqual(choose(tree(node("Indonesian (Indonesia) voices"),node("Download voice pack","true")),False)[0],"stop_language_not_visible")
if __name__=="__main__": unittest.main(verbosity=2)
