#!/usr/bin/env python3
"""Mide la salida del APK instalado en un emulador de laboratorio con una página local."""
import argparse
import json
import os
from pathlib import Path
import re
import secrets
import subprocess as sp
import tempfile
import time
from http.client import HTTPConnection
from xml.etree import ElementTree
from audio_metrics import capture
from salida_pcm import prepare
from verificar_apk import CODE, VERSION

parser = argparse.ArgumentParser(description=__doc__)
group = parser.add_mutually_exclusive_group()
group.add_argument('--solo-reloj',action='store_true',help='Mide el fondo sin ninguna página activa.')
group.add_argument('--privada',action='store_true',help='Abre una pestaña privada mediante la interfaz.')
group.add_argument('--reinicio',action='store_true',help='Cierra el proceso del emulador antes de abrir la página.')
group.add_argument('--al-cargar',action='store_true',
                   help='Mide desde antes de abrir la app y observa intentos automáticos sin tocar la página.')
group.add_argument('--continuo',action='store_true',
                   help='Mide durante 72 segundos y exige que los tres medios avancen durante más de un minuto.')
args = parser.parse_args() if __name__=='__main__' else parser.parse_args([])
serial = os.environ.get('ANDROID_SERIAL','')
if not serial.startswith('emulator-'):
    raise SystemExit("Selecciona un emulador Android desechable.")

package = os.environ.get('BRUMA_PAQUETE','app.bruma.browser')
if package not in ('app.bruma.browser','app.bruma.browser.prueba'):
    raise SystemExit('Paquete de prueba no reconocido')
component = package+'/app.bruma.browser.BrowserActivity'
base = 'http://127.0.0.1:18766'
token = str(10**15+secrets.randbelow(9*10**15))
url = base+'/stress-'+token+('-inicio' if args.al_cargar else '-continuo' if args.continuo else '')


def adb(*parts):
    return sp.check_output(['adb','-s',serial,*parts],text=True).strip()


def nodes(*, compressed=False):
    path = '/sdcard/bruma-probe.xml'
    for attempt in range(4):
        try:
            # The full hierarchy deliberately includes views hidden from accessibility.
            flags=['--compressed'] if compressed else []
            result=adb('shell','uiautomator','dump',*flags,path)
            if 'dumped' not in result.lower():
                raise ValueError("La ventana no está estable")
            tree = ElementTree.fromstring(adb('exec-out','cat',path))
            return [n for n in tree.iter('node') if n.get('package')==package]
        except (ElementTree.ParseError,ValueError,sp.CalledProcessError):
            if attempt==3:
                raise
            time.sleep(.45)
        finally:
            adb('shell','rm','-f',path)


def bounds(n):
    return tuple(map(int,re.findall(r'\d+',n.attrib['bounds'])))


def center(n):
    x,y,r,b = bounds(n)
    return str((x+r)//2),str((y+b)//2)


def choose(text):
    for node in nodes():
        if text in (node.get('text'),node.get('content-desc')):
            adb('shell','input','tap',*center(node))
            time.sleep(.4)
            return
    raise RuntimeError("No se encontró el control de Bruma · "+text)


def open_private():
    adb('shell','am','start','-W','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-n',component)
    choose('Menú')
    choose('Privada')
    if not any(n.get('class')=='android.widget.EditText' and n.get('focused')=='true' for n in nodes()):
        raise RuntimeError('Falta el campo de la nueva pestaña privada')
    # Under CPU pressure adb input can drop keystrokes. Never navigate to
    # a partial address or report a measurement from an unrelated fixture.
    for trial in range(3):
        for i in range(0,len(url),12):
            adb('shell','input','text',url[i:i+12])
        time.sleep(.35)
        field=next((n for n in nodes() if n.get('class')=='android.widget.EditText'
                    and n.get('focused')=='true'),None)
        if field is not None and field.get('text')==url:
            break
        if field is None:
            raise RuntimeError("El campo de dirección perdió el foco")
        if field.get('text'):
            choose('Limpiar')
    else:
        raise RuntimeError("El emulador no introdujo completa la dirección de prueba")
    adb('shell','input','keyevent','66')
    time.sleep(.8)


def secure_window():
    dump = adb('shell','dumpsys','window','windows')
    windows = [part for part in re.split(r'Window #\d+ ',dump)[1:]
               if any(label in part.splitlines()[0] for label in (component,package+'/.BrowserActivity'))]
    if not windows:
        raise RuntimeError("No se pudo identificar la ventana de Bruma")
    return any(re.search(r'\bSECURE\b',part) for part in windows)


def player():
    ui = nodes()
    if not any(n.get('content-desc') in ('Editar dirección, '+url,'Editar dirección, privada, '+url) for n in ui):
        return None
    for n in ui:
        if 'Probar audio, vídeo y Web Audio' in (n.get('text','')+n.get('content-desc','')):
            return center(n)
    # Older providers expose only the container. The local button is at CSS y=43.
    for n in ui:
        if n.get('content-desc')=='Página web':
            x,y,r,b = bounds(n)
            density = int(re.findall(r'\d+',adb('shell','wm','density'))[-1])
            return str((x+r)//2),str(y+round(43*density/160))
    return None


def page_report(since=None):
    # Only the temporary fixture knows the counters. No script bridge or
    # instrumentation is enabled in the delivered browser.
    # The counters must stay on loopback. Avoid automatic redirects and the
    # host's proxy discovery, which can block outside a socket timeout.
    local = HTTPConnection('127.0.0.1',18766,timeout=3)
    try:
        local.request('GET','/medicion/'+token)
        with local.getresponse() as response:
            if response.status!=200:
                raise RuntimeError('El servidor de laboratorio no respondió correctamente')
            ticks = json.load(response)
    finally:
        local.close()
    if since is not None:
        # An old, successful interval cannot attest to playback later in the test.
        ticks = [t for t in ticks if t[11]>since]
    if len(ticks)<6 or ticks[-1][11]<20 or not all(
            all(t[i] is True for i in (4,5,7,12)) and t[8:11]==[0,0,0] for t in ticks):
        raise RuntimeError("No se acreditó la protección de los tres reproductores")
    if args.al_cargar:
        if not all(t[0] in ('running','suspended') for t in ticks):
            raise RuntimeError('No se confirmó el intento automático de Web Audio')
    elif not all(any(t[0]=='running' and t[i]>1 for t in ticks) for i in (1,2,3)):
        raise RuntimeError("No avanzaron las tres pistas y el contexto de audio")
    result = dict(player=ticks[-1],observations=len(ticks),max_playback_s=[max(t[i] for t in ticks) for i in (1,2,3)])
    if since is not None:
        if any(t[0]!='running' or t[6]!='visible' for t in ticks):
            raise RuntimeError('La reproducción no permaneció activa en primer plano')
        result['advances'] = [sum(b[i]>a[i] for a,b in zip(ticks,ticks[1:])) for i in (1,2,3)]
        if min(result['advances'])<5 or ticks[-1][11]<=since+30:
            raise RuntimeError('Las tres pistas deben avanzar en cada intervalo')
    return result


def start_clock():
    # The diagnostic process writes zeros only. It cannot change Bruma's
    # settings, the system volume, or the foreground app's audio focus.
    start = float(adb('shell','date','+%s.%3N'))
    proc = sp.Popen(['adb','-s',serial,'shell','am','instrument','-w',
        '-e','onlyClock','true','-e','longClock','true' if args.continuo else 'false',
        '-e','class','app.bruma.browser.BrowserTest#mixerClock',
        'app.bruma.browser.debug.test/androidx.test.runner.AndroidJUnitRunner'],stdout=sp.PIPE,text=True)
    for _ in range(70):
        logs = adb('logcat','-v','epoch','-d','-s','BrumaProbe:I')
        if any('MIXER_RUNNING' in s and float(s.split()[0])>=start for s in logs.splitlines()):
            return proc
        if proc.poll() is not None:
            raise RuntimeError(proc.communicate()[0])
        time.sleep(.25)
    raise RuntimeError("No pudo iniciarse el reloj de prueba")


def check_release(manifest):
    if not (re.search(r'\bversionName='+re.escape(VERSION)+r'\b',manifest) and
            re.search(r'\bversionCode='+str(CODE)+r'\b',manifest)):
        raise RuntimeError(f"Instala Bruma {VERSION}, compilación {CODE}")


def main():
    if adb('shell','getprop','ro.hardware')!='ranchu':
        raise SystemExit("Dispositivo no admitido")
    manifest = adb('shell','dumpsys','package',package)
    check_release(manifest)
    apk = adb('shell','pm','path',package).splitlines()[0].split(':',1)[1]
    digest = adb('shell','sha256sum',apk).split()[0]
    adb('reverse','tcp:18766','tcp:18766')
    out = Path(os.environ.get('BRUMA_TEST_OUTPUT') or tempfile.mkdtemp(prefix='bruma-apk-')).resolve()
    out.mkdir(parents=True,exist_ok=True)
    print(out,flush=True)
    direct = prepare(serial)
    if args.solo_reloj or args.reinicio or args.al_cargar:
        adb('shell','am','force-stop',package)
        adb('shell','input','keyevent','HOME')
        if sp.run(['adb','-s',serial,'shell','pidof',package],stdout=sp.DEVNULL).returncode==0:
            raise RuntimeError('Sigue activo el proceso firmado')
    if args.privada:
        open_private()
    clock = start_clock() if args.solo_reloj or args.continuo or os.environ.get('BRUMA_CLOCK','true')=='true' else None
    if args.solo_reloj:
        name = 'baseline'
        time.sleep(1)
        if package+'/' in adb('shell','dumpsys','activity','top').split('ACTIVITY ')[-1].splitlines()[0]:
            raise RuntimeError('El navegador sigue en primer plano')
    elif args.al_cargar:
        name = 'release'
    else:
        name = 'release'
        if not args.privada:
            adb('shell','am','start','-W','-a','android.intent.action.VIEW','-d',url,'-n',component)
        for attempt in range(4):
            time.sleep(.65)
            point = player()
            if point:
                break
        else:
            raise SystemExit("No se encontró el reproductor local del navegador firmado")
        if secure_window()!=args.privada:
            raise RuntimeError('El estado de la ventana no corresponde al modo solicitado')
    dest = out/(name+'-'+str(time.time_ns())+'.webm')
    duration = 72 if args.continuo else 12 if args.al_cargar else 9
    mark = time.monotonic()
    if direct: direct.start(duration)
    adb('emu','screenrecord','start','--size','270x600','--fps','6','--time-limit',str(duration),str(dest))
    time.sleep(1.1)
    events = {'baseline' if args.solo_reloj else 'load' if args.al_cargar else 'tap':round(time.monotonic()-mark,3)}
    if not args.solo_reloj:
        if args.al_cargar:
            # The clock and both capture paths are already active. The URL is new.
            # Never tap or grant a media gesture during this test.
            adb('shell','am','start','-W','-a','android.intent.action.VIEW','-d',url,'-n',component)
            time.sleep(max(0,mark+8-time.monotonic()))
            if secure_window():
                raise RuntimeError('La ventana no es la esperada')
        else:
            adb('shell','input','tap',*point)
            time.sleep(3.6)
        if args.continuo:
            intervals = []
            last = 0
            for i in range(9):
                time.sleep(max(0,mark+5+i*8-time.monotonic()))
                interval = page_report(last)
                last = interval['player'][11]
                interval['elapsed_s'] = round(time.monotonic()-mark,3)
                intervals.append(interval)
                print("Intervalo",i+1,"· intentos",last,flush=True)
            if intervals[-1]['elapsed_s']-intervals[0]['elapsed_s']<=60:
                raise RuntimeError("No se cubrió un minuto de reproducción")
            report = dict(player=intervals[-1]['player'],intervals=intervals,
                          observations=sum(s['observations'] for s in intervals),
                          max_playback_s=[max(s['max_playback_s'][i] for s in intervals) for i in range(3)])
        else:
            report = page_report()
        events['verified'] = round(time.monotonic()-mark,3)
        if not args.privada:
            (out/'reproduccion.png').write_bytes(sp.check_output(['adb','-s',serial,'exec-out','screencap','-p']))
    time.sleep(max(0,mark+duration+1-time.monotonic()))
    try:
        result = capture(dest,(537,730,953,1191),duration,events)
    finally:
        if args.privada:
            dest.unlink(missing_ok=True)
    if direct: result['pcm_s16'] = direct.report((537,730,953,1191),events)
    if clock is not None:
        check = clock.communicate(timeout=30)[0]
        if 'OK (1 test)' not in check:
            raise RuntimeError(check)
    result['zero_clock'] = clock is not None
    if not args.solo_reloj:
        result.update(package=package,version=VERSION,version_code=CODE,sha256=digest,cold=args.reinicio or args.al_cargar,
                      auto_start=args.al_cargar,private=args.privada,
                      secure_window=args.privada,**report)
    print(json.dumps(result,indent=2))
    (out/(name+'.json')).write_text(json.dumps(result,indent=2))
    for stream in ([result,result['pcm_s16']] if direct else [result]):
        if stream['sparse'] or stream['peak_dbfs']>=-65 or max(stream['signal_dbfs'].values())>=-75:
            raise SystemExit("Salida insuficiente o señal detectada. Revisa los datos.")
    if not args.solo_reloj:
        print("Reproducción y silencio verificados para el APK instalado.")


if __name__=='__main__':
    main()
