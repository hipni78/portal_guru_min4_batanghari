#!/usr/bin/env python3
"""Official installer only, on a single ephemeral emulator. No APK downloads or account actions."""
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

ENGINE = "com.google.android.tts"
LANGS = {"indonesian", "indonesian (indonesia)", "bahasa indonesia", "indonesia", "bahasa indonesia (indonesia)"}
# Exact detail title observed in the failed emulator run. Do not treat the
# language list, bare "Indonesian", or another language's screen as permission.
DETAILS = {"indonesian (indonesia) voices", "indonesian voices", "suara bahasa indonesia", "suara bahasa indonesia (indonesia)"}
DOWNLOADS = {"download", "download voice", "download voice data", "download voice pack", "install", "install voice data", "unduh", "unduh suara", "instal"}
SIZED_DOWNLOAD = re.compile(r"download\s*\(\s*~?\s*\d{1,3}(?:[.,]\d+)?\s*(?:kb|mb)\s*\)")
def explicit_download(n):
    return any(label in DOWNLOADS or SIZED_DOWNLOAD.fullmatch(label) for label in labels(n))
STOP_TEXT = {"sign in", "add account", "create account", "log in", "masuk", "tambahkan akun"}
def labels(n):
    return {n.get(k, "").strip().casefold() for k in ("text", "content-desc")} - {""}
def bounds(n):
    m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
    if not m: return None
    x,y,X,Y = map(int,m.groups())
    return (x,y,X,Y) if X>x and Y>y else None
def choose(root, selected=False):
    nodes=list(root.iter("node"))
    # Never interact with a foreign foreground package or a sign-in screen.
    packages={n.get("package") for n in nodes if n.get("package")}
    if ENGINE not in packages or packages - {ENGINE,"com.android.systemui"}:
        return "stop_foreign_ui", None
    if any(labels(n)&STOP_TEXT for n in nodes):
        return "stop_account_ui", None
    parents={child:parent for parent in nodes for child in parent}
    def clickable(node):
        while node is not None:
            if node.get("package")==ENGINE and node.get("clickable")=="true" and node.get("enabled")=="true" and bounds(node):
                return bounds(node)
            node=parents.get(node)
        return None
    lang=[n for n in nodes if n.get("package")==ENGINE and labels(n)&LANGS]
    if not selected:
        targets=sorted({b for n in lang if (b:=clickable(n))})
        if len(targets)==1:return "language",targets[0]
        if len(targets)>1:return "stop_ambiguous_language",None
        scroll=[bounds(n) for n in nodes if n.get("package")==ENGINE and n.get("scrollable")=="true" and bounds(n)]
        if len(scroll)==1:return "scroll",scroll[0]
        return "stop_language_not_visible",None
    # Only after the exact Indonesian language row was selected and the official
    # detail screen has its exact Indonesian title; deduplicate text + content-desc
    # when both point to the same clickable control. A language list is not a detail page.
    official_labels={label for n in nodes if n.get("package")==ENGINE for label in labels(n)}
    if not official_labels & DETAILS:return "stop_indonesian_context_missing",None
    if any(label.endswith(" voices") and label not in DETAILS for label in official_labels):
        return "stop_ambiguous_voice_context",None
    targets=sorted({b for n in nodes if n.get("package")==ENGINE and explicit_download(n) if (b:=clickable(n))})
    if len(targets)==1:return "download",targets[0]
    if len(targets)>1:return "stop_ambiguous_download",None
    return "wait_no_explicit_download",None

def adb(*args, timeout=25):
    r=subprocess.run(["adb","-s",os.environ["ANDROID_SERIAL"],*args],text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=timeout,check=True)
    return r.stdout.strip()
def snapshot(counter):
    adb("shell","uiautomator","dump","--compressed","/sdcard/min4_tts_installer.xml")
    xml=adb("shell","cat","/sdcard/min4_tts_installer.xml")
    Path(f"tts-ui-{counter:02d}.xml").write_text(xml)
    root=ET.fromstring(xml)
    print("TTS_INSTALL_UI",counter," | ".join(sorted({x for n in root.iter("node") if n.get("package")==ENGINE for x in labels(n)}))[:2400],flush=True)
    return root
def tap(b):
    x,y,X,Y=b
    adb("shell","input","tap",str((x+X)//2),str((y+Y)//2))
def main():
    serial=os.environ.get("ANDROID_SERIAL","")
    if not re.fullmatch(r"emulator-\d+",serial) or adb("shell","getprop","ro.kernel.qemu")!="1":
        raise RuntimeError("BLOCKED_NOT_EPHEMERAL_EMULATOR")
    action="android.speech.tts.engine.INSTALL_TTS_DATA"
    resolved=adb("shell","cmd","package","resolve-activity","--brief","-a",action,"-p",ENGINE)
    print("TTS_INSTALL_RESOLVE",resolved,flush=True)
    if not any(line.startswith(ENGINE+"/") for line in resolved.splitlines()):
        print("TTS_PROVISION_ATTEMPT=NO_OFFICIAL_INSTALL_ACTIVITY");return
    print("TTS_INSTALL_LAUNCH",adb("shell","am","start","-W","-a",action,"-p",ENGINE),flush=True)
    time.sleep(3)
    selected=False
    seen=set()
    for i in range(14):
        try:root=snapshot(i)
        except (subprocess.SubprocessError,ET.ParseError) as e:
            print("TTS_PROVISION_ATTEMPT=UI_DUMP_UNAVAILABLE",type(e).__name__,flush=True);return
        decision,b=choose(root,selected)
        print("TTS_INSTALL_DECISION",decision,flush=True)
        if decision=="language":
            tap(b);selected=True;time.sleep(4)
        elif decision=="download":
            tap(b);print("TTS_PROVISION_ATTEMPT=OFFICIAL_DOWNLOAD_CONTROL_TAPPED",flush=True)
            # Observe the official detail page without any extra clicks. UI status
            # is not proof of installation; the independent catalog must confirm.
            for n in range(14,26):
                time.sleep(4)
                try: detail=snapshot(n)
                except (subprocess.SubprocessError,ET.ParseError):break
                ns=list(detail.iter("node"));packages={x.get("package") for x in ns if x.get("package")}
                visible={label for x in ns if x.get("package")==ENGINE for label in labels(x)}
                if ENGINE not in packages or packages-{ENGINE,"com.android.systemui"} or visible&STOP_TEXT or not visible&DETAILS:
                    print("TTS_INSTALL_OBSERVATION=CONTEXT_CHANGED",flush=True);break
                if "delete voice pack" in visible:
                    print("TTS_INSTALL_OBSERVATION=DELETE_CONTROL_PRESENT",flush=True);break
            return
        elif decision=="scroll":
            signature=tuple(sorted({x for n in root.iter("node") for x in labels(n)}))
            if signature in seen: print("TTS_PROVISION_ATTEMPT=LANGUAGE_NOT_FOUND");return
            seen.add(signature);x,y,X,Y=b
            adb("shell","input","swipe",str((x+X)//2),str(y+3*(Y-y)//4),str((x+X)//2),str(y+(Y-y)//4),"450")
            time.sleep(1)
        else:
            print("TTS_PROVISION_ATTEMPT="+decision.upper(),flush=True);return
    print("TTS_PROVISION_ATTEMPT=SEARCH_LIMIT_REACHED")
if __name__=="__main__":
    try: main()
    except Exception as e:
        print("TTS_PROVISION_ATTEMPT=COMMAND_FAILED",type(e).__name__,str(e),flush=True)
        raise
