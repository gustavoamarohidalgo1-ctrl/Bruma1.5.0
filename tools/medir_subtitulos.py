#!/usr/bin/env python3
"""Prueba real de subtítulos y salida PCM en el emulador con sitio_video.py.
Se conservan los resultados del laboratorio, nunca la señal ni el texto de una pista."""
import json,os,time,re,subprocess as sp,sys
from pathlib import Path
sys.path.insert(0,str(Path.cwd()/'tools'))
from salida_pcm import prepare

if not __debug__: raise SystemExit("Ejecuta las verificaciones sin -O")
serial=os.environ['ANDROID_SERIAL']
assert re.fullmatch(r'emulator-\d+',serial)
def adb(*parts,raw=False):
    data=sp.check_output(['adb','-s',serial,*parts])
    return data if raw else data.decode().strip()
name=adb('emu','avd','name').splitlines()[0]
assert adb('shell','getprop','ro.hardware')=='ranchu'
out=Path(os.environ['BRUMA_CC_OUTPUT'])
out.mkdir(parents=True,exist_ok=True)
def lines(tag,start):
    data=adb('logcat','-d','-v','epoch','-s',tag+':I')
    return [(float(s.split()[0]),s.split(tag,1)[1].lstrip(" :")) for s in data.splitlines()
            if tag in s and re.match(r'^\s*[0-9]+\.',s) and float(s.split()[0])>=start]
def startcase(method,mode):
    start=float(adb('shell','date','+%s.%3N'))
    p=sp.Popen(['adb','-s',serial,'shell','am','instrument','-w','--no-window-animation','-e','fixture','true','-e','lab','true',
       '-e','texto',mode,'-e','class','app.bruma.browser.'+method,'app.bruma.browser.debug.test/androidx.test.runner.AndroidJUnitRunner'],
        stdout=sp.PIPE,text=True)
    return p,start
def run(mode):
    dst=out/(name+'-'+mode+'.json')
    if dst.exists():raise FileExistsError(dst)
    info={'avd':name, 'prueba':mode,'sistema':adb('shell','getprop','ro.build.version.release')}
    assert mode in ('control','normal','privada')
    reader=prepare(serial); assert reader
    p,start=startcase('CaptionSampleTest#medir',mode)
    ready=False
    for _ in range(200):
        if any(s=='LISTO_'+mode for t,s in lines('BrumaCCLab',start)):
            ready=True;break
        if p.poll()!=None:break
        time.sleep(.08)
    if not ready:
        reader.worker.terminate()
        print(p.communicate(timeout=15)[0])
        raise RuntimeError('No se preparó el reproductor')
    mark=float(adb('shell','date','+%s.%3N'))
    reader.start(8)
    info['junit']=p.communicate(timeout=45)[0].strip()
    valid='OK (1 test)' in info['junit']
    data=lines('BrumaCCLab',start)
    events={s.split('_')[0]:round(t-mark,3) for t,s in data if s.startswith(('AVANCE_','TEXTO_'))}
    info['video']={s.split('_')[0]:json.loads(s.split(' ',1)[1]) for _,s in data if not s.startswith('LISTO_')}
    info['pcm']=reader.report([730],events or {'diagnostico':3.0})
    if valid and mode=='normal':
        shot=adb('exec-out','run-as','app.bruma.browser.debug','cat','cache/subtitulos.png',raw=True)
        assert shot.startswith(b'\x89PNG')
        (out/(name+'-subtitulos.png')).write_bytes(shot)
    pcm = info['pcm']
    assert not pcm['sparse'], 'Faltan muestras en la medición de subtítulos'
    assert info['video']['AVANCE'][5]==0 and info['video']['AVANCE'][4][0][0]=='disabled'
    assert info['video']['FINAL'][0]>5 and info['video']['TEXTO'][4][0][:4]==['showing','es',2,1]
    assert info['video']['FINAL'][4][0][:4]==['showing','es',2,1] and info['video']['FINAL'][5]==1
    level = pcm['signal_dbfs']['730']
    if mode == 'control':
        assert level > -60
    else:
        assert level < -75
        assert info['video']['FINAL'][2] and info['video']['FINAL'][3]==0
    dst.write_text(json.dumps(info,ensure_ascii=False,indent=2)+'\n')
    assert valid and p.returncode==0,info['junit']
    print(name,mode,'OK',info.get('pcm',{}).get('signal_dbfs'),flush=True)
for mode in sys.argv[1:] or ('control','normal','privada'):
    run(mode)
