#!/usr/bin/env python3
"""Tap only unique exact buttons in the disposable pilot emulator, never a real phone."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
PKG='id.min4.bellphysicalpilot'
SERIAL=os.environ.get('ANDROID_SERIAL','')
def adb(*args):
    return subprocess.check_output(['adb','-s',SERIAL,*args],text=True,stderr=subprocess.STDOUT,timeout=25).strip()
def snapshot():
    adb('shell','uiautomator','dump','--compressed','/sdcard/min4physical-ui.xml')
    return ET.fromstring(adb('shell','cat','/sdcard/min4physical-ui.xml'))
def run(action,value):
    if not re.fullmatch(r'emulator-\d+',SERIAL) or adb('shell','getprop','ro.kernel.qemu')!='1':raise RuntimeError('not disposable emulator')
    for i in range(8):
        root=snapshot();nodes=[n for n in root.iter('node') if n.get('package')==PKG]
        if action=='wait':
            found=[n for n in nodes if value in n.get('text','')]
            if found:print('PHYSICAL_UI_OBSERVED',value,flush=True);return
        else:
            found=[n for n in nodes if n.get('text','').casefold()==value.casefold() and n.get('enabled')=='true' and n.get('clickable')=='true']
            if len(found)==1:
                x,y,X,Y=map(int,re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]',found[0].get('bounds','')).groups())
                adb('shell','input','tap',str((x+X)//2),str((y+Y)//2));print('PHYSICAL_UI_TAPPED',value,flush=True);return
            if len(found)>1:raise RuntimeError('ambiguous target')
        time.sleep(2)
    print('PHYSICAL_UI_BLOCKED',action,value,flush=True)
    print('UI labels:',[n.get('text','')[:300] for n in nodes]);raise RuntimeError('expected target unavailable')
if __name__=='__main__':run(sys.argv[1],sys.argv[2])
