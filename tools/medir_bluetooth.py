#!/usr/bin/env python3
"""Mide el audio recibido por un receptor virtual en el emulador, sin reproducirlo."""
import argparse
import array
import json
import os
from pathlib import Path
import re
import struct
import subprocess as sp
import sys
import time

from audio_metrics import RATE,measure,coverage,check_signals
import medir_firmada as app

def require(condition,message):
    if not condition:
        raise RuntimeError(message)

def route():
    data=app.adb('shell','dumpsys','audio').split('- STREAM_MUSIC:',1)[1].splitlines()[1:16]
    require(any('Muted: false' in s for s in data),'El sistema tiene el volumen multimedia silenciado')
    return next(r.strip().split()[1].split('(')[0] for r in data if 'Devices:' in r)

def command(folder,cmd):
    marker=folder/'control'
    require(not marker.exists(),'El receptor sigue ocupado')
    stage=folder/'control.tmp'
    with stage.open('x') as f:
        f.write(cmd)
    stage.replace(marker)
    for _ in range(140):
        if not marker.exists():return
        time.sleep(.04)
    raise RuntimeError('No responde el receptor virtual')

def positive():
    start=float(app.adb('shell','date','+%s.%3N'))
    runner='app.bruma.browser.debug.test/androidx.test.runner.AndroidJUnitRunner'
    proc=sp.Popen(['adb','-s',app.serial,'shell','am','instrument','-w','-e','fixture','true',
        '-e','probe','stressControl','-e','sampleClock','true','-e','class',
        'app.bruma.browser.BrowserTest#audioProbe',runner],stdout=sp.PIPE,text=True)
    for _ in range(150):
        if proc.poll() is not None:raise RuntimeError(proc.communicate()[0])
        logs=app.adb('logcat','-v','epoch','-d','-s','BrumaProbe:I')
        if any('READY_stressControl' in l and float(l.split()[0])>=start for l in logs.splitlines()):
            return proc,start
        time.sleep(.2)
    raise RuntimeError('El control no está preparado')

def report_control(start):
    lines=[l for l in app.adb('logcat','-v','epoch','-d','-s','BrumaProbe:I').splitlines()
           if 'BrumaProbe:' in l and float(l.split()[0])>=start]
    def values(phase):
        tag=phase+'_stressControl '
        return json.loads(next(l.split(tag,1)[1].split(' clock=')[0] for l in lines if tag in l))
    initial,final=values('PLAY'),values('END')
    require(initial[0]=='running' and min(initial[1:4])>.18 and not initial[-1] and
            initial[8:11]==[1,1,1] and final[11]>=30,'Falta la referencia con sonido')
    return dict(player=final,at_play=initial)

def analyse(path, t0,duration,events):
    packet_header=struct.Struct('>dHII')
    timestamps=[]
    frames=bytearray()
    previous=None
    expected_count=0
    with path.open('rb') as src:
        while header:=src.read(packet_header.size):
            t,seq,stamp,size=packet_header.unpack(header)
            packet=src.read(size)
            assert size==len(packet) and 4<size<65536
            if t<t0 or t>t0+duration:continue
            assert packet[0]&0xf0==0 and packet[1]==0x9c
            count=packet[0]&15
            assert count>0
            if previous is not None:
                assert seq==(previous[0]+1)&65535,(previous[0],seq)
                assert stamp==(previous[1]+previous[2]*128)&0xffffffff,(previous,stamp)
            previous=seq,stamp,count
            expected_count+=128*count
            timestamps.append(t-t0)
            frames+=packet[1:]
    if not frames:raise RuntimeError('Sin paquetes SBC recibidos')
    decoded=sp.check_output(['ffmpeg','-loglevel','error','-xerror','-nostdin','-f','sbc','-i','pipe:0','-ar','44100','-ac','2','-f','s16le','pipe:1'],input=bytes(frames))
    samples=array.array('h');samples.frombytes(decoded)
    if sys.byteorder=='big':samples.byteswap()
    assert expected_count==len(samples)//2
    if events is None:
        detected=next(i for i,value in enumerate(samples) if abs(value)>60)
        events=dict(first_signal=round(timestamps[0]+(detected//2)/RATE,4))
    result=coverage(timestamps,expected_count,duration,events)
    result.update(measure([[v/32768 for v in samples[i::2]] for i in (0,1)],(537,730,953,1191)))
    result.update(format='sbc',rate=RATE,packets=len(timestamps),rtp_in_order=True,
                  peak_int=max(abs(v) for v in samples),nonzero_samples=sum(v!=0 for v in samples))
    return result

def require_stopped():
    process=sp.run(['adb','-s',app.serial,'shell','pidof',app.package],capture_output=True)
    require(process.returncode==1 and not process.stdout.strip() and not process.stderr.strip(),
            'No se pudo confirmar que la aplicación está detenida')


def switch_output(folder,reader,initial):
    print('start',file=reader.stdin,flush=True)
    t0=float(reader.stdout.readline().strip())
    time.sleep(.18)
    command(folder,'disconnect')
    for _ in range(30):
        if route()=='speaker':break
        time.sleep(.1)
    else:
        raise RuntimeError('No se confirmó la vuelta al altavoz')
    delay=round(time.time()-t0,3)
    time.sleep(max(0,t0+5-time.time()))
    if initial.get('browser_closed'):
        require_stopped()
        details=dict(browser_closed=True)
    else:
        later=app.page_report()
        require(later['player'][11]>initial['player'][11]+20,
                'No se verificó la reproducción tras la desconexión')
        details=dict(player_before=initial['player'],player_after=later['player'],
                     observations=later['observations'])
    mark=round(time.time()-t0-3,3)
    require(route()=='speaker','Se perdió la salida del altavoz virtual')
    data=json.loads(reader.communicate(timeout=30)[0])
    require(reader.returncode==0 and 0<delay<3 and .4<mark<4.6,'Fallo del lector PCM')
    data['post']['events_s']={'confirmed':mark}
    return dict(after=data['post'],change=data['earlier'],from_route='bt_a2dp',to_route='speaker',
                speaker_confirmed_s=delay,speaker_window_s=3,**details)

def measure_route(folder,mode,name,reference):
    active=route()
    require('a2dp' in active.lower(),'La salida activa debe ser el receptor Bluetooth de prueba')
    info=app.adb('shell','dumpsys','package',app.package)
    app.check_release(info)
    apk=app.adb('shell','pm','path',app.package).splitlines()[0].split(':',1)[1]
    digest=app.adb('shell','sha256sum',apk).split()[0]
    system=int(app.adb('shell','getprop','ro.build.version.release').split('.')[0])
    app.adb('reverse','tcp:18766','tcp:18766')
    app.adb('shell','am','force-stop',app.package)
    app.adb('shell','input','keyevent','HOME')
    signed=mode in ('aplicacion','desconexion')
    switch=mode in ('desconexion','desconexion-fondo')
    reader=None
    if signed:
        app.adb('shell','am','start','-W','-a','android.intent.action.VIEW','-d',app.url,'-n',app.component)
        for _ in range(5):
            time.sleep(.6)
            point=app.player()
            if point:break
        else:raise RuntimeError('Falta la página local')
    if switch:
        require(os.environ.get('BRUMA_GRPC_INFO'),'Falta la ficha del emulador')
        script=Path(__file__).with_name('salida_transicion.py')
        reader=sp.Popen([sys.executable,'-u',script],stdout=sp.PIPE,stdin=sp.PIPE,text=True)
        require(reader.stdout.readline().strip()=='READY','Sin salida PCM')
    if mode=='control':
        clock,start=positive()
    else:
        clock=app.start_clock()
        time.sleep(.9)
    duration=5 if switch else 8
    capture=folder/(name+'.rtp')
    require(not capture.exists(),'Ya existe ese registro')
    command(folder,'start '+name)
    t0=time.monotonic()
    events,extra=None,{}
    try:
        if signed:
            time.sleep(.9 if switch else 1.35)
            events={'tap':round(time.monotonic()-t0,3)}
            app.adb('shell','input','tap',*point)
            time.sleep(3.05 if switch else 3.6)
            extra=app.page_report()
            events['verified']=round(time.monotonic()-t0,3)
        elif mode in ('fondo','desconexion-fondo'):
            require_stopped()
            events={'baseline':round(time.monotonic()-t0+.1,3)}
            extra=dict(browser_closed=True)
        time.sleep(max(0,t0+duration+.25-time.monotonic()))
    finally:
        command(folder,'finish')
    require(route()==active,'El destino cambió antes de terminar la captura')
    if switch:
        extra=switch_output(folder,reader,extra)
    status=clock.communicate(timeout=180)[0]
    require('OK (1 test)' in status,'No se pudo comprobar el proceso de diagnóstico')
    if mode=='control':
        extra=report_control(start)
    try:
        stream=analyse(capture,t0,duration,events)
    finally:
        capture.unlink(missing_ok=True)
    stream.update(device=active,android=system)
    if switch:
        result=dict(before=stream,android=system,sha256=digest,**extra)
    else:
        stream.update(kind=dict(fondo='baseline',control='stressControl',aplicacion='release')[mode],**extra)
        if signed:stream['sha256']=digest
        result=stream
    (folder/(name+'.json')).write_text(json.dumps(result,indent=2)+'\n')
    print('Destino',active,'· paquetes',stream['packets'],'· muestras por canal',stream['samples_per_channel'])
    print('Cobertura',stream['coverage_fraction'],'· pico',stream['peak_dbfs'],'dBFS')
    for entry in ([stream,result['after']] if switch else [stream]):
        require(not entry['sparse'] and entry['coverage_fraction']<=1.05,'Se requiere una captura completa')
        if mode=='control':
            check_signals(dict(stressControl=entry))
        else:
            check_signals(dict(stressControl=reference,stress=entry))
    if switch and result['change']:
        check_signals(dict(stressControl=reference,stress=result['change']))
    print('Prueba completada',name)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--dir',type=Path,required=True,help='Carpeta del receptor de laboratorio')
    parser.add_argument('modo',choices=['control','aplicacion','fondo','desconexion','desconexion-fondo','cerrar'])
    parser.add_argument('--nombre',help='Nombre del registro. Usa minúsculas, cifras o guiones')
    parser.add_argument('--control',default='control',help='Nombre del registro de control')
    args=parser.parse_args()
    folder=args.dir.resolve()
    name=args.nombre or args.modo
    require(sys.version_info>=(3,12) and __debug__,'Usa Python 3.12 o superior sin optimizaciones')
    require(app.adb('shell','getprop','ro.hardware')=='ranchu' and folder.is_dir(),'Solo para el emulador de laboratorio')
    require(all(re.fullmatch('[a-z0-9-]+',s) for s in (name,args.control)),'Nombre de ensayo no válido')
    if args.modo=='cerrar':
        command(folder,'stop')
        return
    require(not (folder/(name+'.json')).exists(),'Elige otro nombre de registro')
    reference=None
    if args.modo!='control':
        reference=json.loads((folder/(args.control+'.json')).read_text())
        require(reference['kind']=='stressControl' and not reference['sparse'] and
                reference['coverage_fraction']<=1.05,'Falta un control válido')
        check_signals(dict(stressControl=reference))
    measure_route(folder,args.modo,name,reference)

if __name__=='__main__':main()
