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
def catalog(limit):
    # Explicit fresh UI probe. The surrounding CI also checks actual logcat
    # engine/candidate count. Only this read-only catalog button may be retried.
    if not re.fullmatch(r'emulator-\d+',SERIAL) or adb('shell','getprop','ro.kernel.qemu')!='1':raise RuntimeError('not disposable emulator')
    run('tap','Periksa suara offline')
    end=time.monotonic()+float(limit);last=time.monotonic();checked=0
    while time.monotonic()<end:
        root=snapshot();nodes=[n for n in root.iter('node') if n.get('package')==PKG]
        statuses=[n.get('text','') for n in nodes if n.get('text','').startswith('Suara Indonesia offline:')]
        if any(x.startswith('Suara Indonesia offline: SIAP (') for x in statuses):
            print('PHYSICAL_UI_CATALOG_READY',statuses,flush=True);return
        if time.monotonic()-last>=10 and any(('BELUM SIAP' in x or 'gagal memeriksa' in x or 'mesin tidak tersedia' in x) for x in statuses):
            run('tap','Periksa suara offline');last=time.monotonic();checked+=1
            print('PHYSICAL_UI_CATALOG_RECHECK',checked,flush=True)
        time.sleep(2)
    print('PHYSICAL_UI_CATALOG_BLOCKED',statuses,flush=True);raise RuntimeError('installed offline Indonesian voice not observed')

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
if __name__=='__main__':
    if sys.argv[1]=='catalog':catalog(sys.argv[2])
    else:run(sys.argv[1],sys.argv[2])
