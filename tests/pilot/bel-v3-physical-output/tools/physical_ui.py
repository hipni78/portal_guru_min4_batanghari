#!/usr/bin/env python3
"""Exact pilot UI taps and a fresh, correlated Android TTS catalog proof."""
import os, re, subprocess, sys, time, uuid, xml.etree.ElementTree as ET
from pathlib import Path
PKG='id.min4.bellphysicalpilot'
SERIAL=os.environ.get('ANDROID_SERIAL','')
PROBE=r'[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}'
READY=re.compile(r'Suara Indonesia offline: SIAP \(([1-9][0-9]*) pilihan\)')
def adb(*args):
    return subprocess.check_output(['adb','-s',SERIAL,*args],text=True,stderr=subprocess.STDOUT,timeout=25).strip()
def guard():
    if not re.fullmatch(r'emulator-\d+',SERIAL) or adb('shell','getprop','ro.kernel.qemu')!='1':
        raise RuntimeError('not disposable emulator')
def snapshot():
    # Never read an older successful XML dump if this dump fails.
    path='/sdcard/min4physical-ui.xml'
    for attempt in range(3):
        try:
            adb('shell','rm','-f',path)
            adb('shell','uiautomator','dump','--compressed',path)
            return ET.fromstring(adb('shell','cat',path))
        except (subprocess.SubprocessError, ET.ParseError) as ex:
            print('PHYSICAL_UI_SNAPSHOT_RETRY',attempt+1,type(ex).__name__,flush=True)
            if attempt==2:raise
            time.sleep(1)
def app_nodes(root):return [n for n in root.iter('node') if n.get('package')==PKG]
def result_proof(root,status,due_wall,due_elapsed):
    """Only real app nodes: same terminal run, no synthetic or stale witness."""
    if status not in ('TECHNICAL_PASS','FAILED'):return False
    if not re.fullmatch(r'[1-9][0-9]*',str(due_wall)) or not re.fullmatch(r'[1-9][0-9]*',str(due_elapsed)):return False
    nodes=[n.get('text','').splitlines() for n in app_nodes(root)]
    headers=[lines for lines in nodes if any(x.startswith('Status uji: ') for x in lines)]
    reports=[lines for lines in nodes if lines and lines[0]=='MIN4 PHYSICAL TEST ONLY']
    if len(headers)!=1 or len(reports)!=1:return False
    h,r=headers[0],reports[0]
    expected_audibility='AUDIBILITY_NOT_OBSERVED' if status=='TECHNICAL_PASS' else 'TECHNICAL_NOT_PASS'
    fields={'status':status,'due_wall':str(due_wall),'due_elapsed':str(due_elapsed),'observation':'NOT_RECORDED','audibility':expected_audibility}
    return ([v for v in h if v.startswith('Status uji: ')]==['Status uji: '+status]
        and [v for v in h if v.startswith('Saksi pengguna: ')]==['Saksi pengguna: belum dicatat (observation=NOT_RECORDED)']
        and all([v for v in r if v.startswith(key+'=')]==[key+'='+value] for key,value in fields.items()))
def capture_result(status,due_wall,due_elapsed,destination):
    """Bounded fresh dump retry, without rearming or replaying a bell.

    Unique remote path on every attempt prevents a failed UiAutomation process
    from returning a previous valid XML. Save only an independently parsed,
    same-run actual UI dump. No status or witness synthesis.
    """
    guard()
    output=Path(destination)
    if output.name!=str(output) or not re.fullmatch(r'ui-result-[a-z0-9-]+\.xml',output.name):raise ValueError('invalid result path')
    output.unlink(missing_ok=True)
    tmp=output.with_suffix('.xml.tmp')
    tmp.unlink(missing_ok=True)
    for attempt in range(5):
        remote='/sdcard/min4physical-result-'+uuid.uuid4().hex+'.xml'
        try:
            adb('shell','uiautomator','dump',remote)
            raw=adb('shell','cat',remote)
            root=ET.fromstring(raw)
            if not result_proof(root,status,due_wall,due_elapsed):raise ValueError('same-run terminal UI evidence mismatch')
            tmp.write_text(raw,encoding='utf-8')
            os.replace(tmp,output)
            print(f'PHYSICAL_UI_RESULT_SAVED status={status} due_wall={due_wall} due_elapsed={due_elapsed} witness=NOT_RECORDED file={output}',flush=True)
            return
        except (subprocess.SubprocessError,ET.ParseError,ValueError) as ex:
            tmp.unlink(missing_ok=True)
            print('PHYSICAL_UI_RESULT_RETRY',attempt+1,type(ex).__name__,flush=True)
            if attempt==4:raise RuntimeError('fresh correlated terminal UI evidence unavailable') from ex
            time.sleep(2)
        finally:
            try:adb('shell','rm','-f',remote)
            except subprocess.SubprocessError:pass

def ready_ui(root):
    matches=[]
    for n in app_nodes(root):
        text=n.get('text',''); desc=n.get('content-desc','')
        # Accessibility may expose the TextView as text, description, or both.
        m=re.fullmatch(r'(Suara Indonesia offline: SIAP \([1-9][0-9]* pilihan\)); probe_id=('+PROBE+')',desc)
        if m and (not text or text==m.group(1)):
            matches.append((m.group(2),int(READY.fullmatch(m.group(1)).group(1))))
    return matches[0] if len(matches)==1 else None
def fresh_catalog(root,logs,prior_ids,expected_offline):
    ui=ready_ui(root)
    if not ui or ui[0] in prior_ids:return None
    probe,count=ui
    starts=[i for i,line in enumerate(logs.splitlines()) if line==f'PHYSICAL_CATALOG_PROBE_STARTED probe_id={probe} offline={expected_offline}']
    exact=re.compile(r'PHYSICAL_CATALOG engine=com\.google\.android\.tts init_status=0 locale_status=-?[0-9]+ voices=[0-9]+ id_voices=[0-9]+ id_offline=[0-9]+ id_not_installed=[0-9]+ id_candidates='+str(count)+r' probe_id='+re.escape(probe)+r' offline='+str(expected_offline))
    rows=[(i,line) for i,line in enumerate(logs.splitlines()) if exact.fullmatch(line)]
    if len(starts)==1 and len(rows)==1 and starts[0]<rows[0][0]:return rows[0][1]
    return None
def catalog(limit,expected_offline):
    guard()
    root=snapshot()
    prior_ids=set(re.findall(r'probe_id=('+PROBE+')',ET.tostring(root,encoding='unicode')))
    # Also fence off ANY probe already in logcat before the tap, even if
    # a previous probe is still pending or its old UI is not visible.
    read_logs=lambda:adb('logcat','-d','-v','raw','-s','MIN4PhysicalPilot:I','*:S')
    prior_ids.update(re.findall(r'probe_id=('+PROBE+')',read_logs()))
    run('tap','Periksa suara offline')
    end=time.monotonic()+float(limit);last=time.monotonic();checked=0;statuses=[]
    while time.monotonic()<end:
        root=snapshot();logs=read_logs()
        matched=fresh_catalog(root,logs,prior_ids,expected_offline)
        if matched:
            print('PHYSICAL_UI_CATALOG_READY',ready_ui(root),f'offline={expected_offline}',flush=True)
            print('PHYSICAL_UI_CATALOG_MATCH '+matched,flush=True)
            return
        statuses=[n.get('text','') for n in app_nodes(root) if n.get('text','').startswith('Suara Indonesia offline:')]
        if time.monotonic()-last>=10 and any(('BELUM SIAP' in x or 'gagal memeriksa' in x or 'mesin tidak tersedia' in x) for x in statuses):
            prior_ids.update(re.findall(r'probe_id=('+PROBE+')',logs))
            run('tap','Periksa suara offline');last=time.monotonic();checked+=1
            print('PHYSICAL_UI_CATALOG_RECHECK',checked,flush=True)
        time.sleep(2)
    print('PHYSICAL_UI_CATALOG_BLOCKED fresh_log_and_ui_required',statuses,f'offline={expected_offline}',flush=True)
    print('PHYSICAL_UI_CATALOG_LAST_NATIVE_LOG',read_logs(),flush=True)
    raise RuntimeError('fresh matched official offline Indonesian voice catalog not observed')
def run(action,value):
    guard()
    for i in range(8):
        root=snapshot();nodes=app_nodes(root)
        if action=='wait':
            found=[n for n in nodes if value in n.get('text','')]
            if found:print('PHYSICAL_UI_OBSERVED',value,flush=True);return
        elif action in ('tap','tap_scroll'):
            found=[n for n in nodes if n.get('text','').casefold()==value.casefold() and n.get('enabled')=='true' and n.get('clickable')=='true']
            if len(found)==1:
                x,y,X,Y=map(int,re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]',found[0].get('bounds','')).groups())
                adb('shell','input','tap',str((x+X)//2),str((y+Y)//2));print('PHYSICAL_UI_TAPPED',value,flush=True);return
            if len(found)>1:raise RuntimeError('ambiguous target')
            if action=='tap_scroll':
                # Exact text is still required; scroll only inside the disposable pilot UI.
                if not nodes:raise RuntimeError('pilot not visible')
                adb('shell','input','swipe','540','2030','540','520','450')
        else:raise RuntimeError('unknown UI action')
        time.sleep(2)
    print('PHYSICAL_UI_BLOCKED',action,value,flush=True)
    print('UI labels:',[n.get('text','')[:300] for n in nodes]);raise RuntimeError('expected target unavailable')
if __name__=='__main__':
    if sys.argv[1]=='catalog':
        mode=int(sys.argv[3])
        if mode not in (0,1):raise RuntimeError('invalid expected network state')
        catalog(sys.argv[2],mode)
    elif sys.argv[1]=='result':capture_result(*sys.argv[2:6])
    else:run(sys.argv[1],sys.argv[2])
