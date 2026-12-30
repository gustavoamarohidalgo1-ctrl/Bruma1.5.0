"""Prueba de convivencia con una segunda app. Solo emuladores privados del ensayo."""
import sys,os,subprocess as sp,time,json,re
from pathlib import Path
sys.path.insert(0,str(Path.cwd()/'tools'))
import medir_firmada as app
from externo import focus_events, volume as media_volume
adb=app.adb
serial=app.serial
if not __debug__: raise SystemExit("Ejecuta las verificaciones sin -O")
mode=sys.argv[1]
assert mode in ['solo','control','normal','privada','regreso','automatico']
assert serial.startswith('emulator-') and adb('shell','getprop','ro.hardware')=='ranchu'
name=adb('emu','avd','name').splitlines()[0]
assert name in ['BrumaNuevo','BrumaClasico','Bruma16K']
out=Path(os.environ['BRUMA_COEX_OUTPUT'])
out.mkdir(parents=True,exist_ok=True)
key=out/(name+'-'+mode+'.json')
if key.exists(): raise FileExistsError(key)
digest=adb('shell','sha256sum',adb('shell','pm','path',app.package).split(':',1)[1]).split()[0]
assert digest==json.loads((out.parent/'apk-local.json').read_text())['sha256']
def ctl_name(which):
    return adb('shell','am','start','-W','--ez','laboratorio','true','-n','lab.'+which+'/.Inicio')
def volume():
    return media_volume(adb)
def stop():
    for p in ('lab.testigo','lab.control',app.package):adb('shell','am','force-stop',p)
def logevents():
    return focus_events(adb,t0)
def start():
    if mode=='privada':app.open_private()
    else: adb('shell','am','start','-W','-a','android.intent.action.VIEW','-d',app.url,'-n',app.component)
def ready():
    for _ in range(3):
        time.sleep(.65)
        point=app.player()
        if point:break
    assert point and app.secure_window()==(mode=='privada')
    return point
def go():
    events={}
    result={'avd':name,'android':adb('shell','getprop','ro.build.version.release'),'apk':digest,'mode':mode}
    result['volume_before']=volume()
    assert 'Status: ok' in ctl_name('testigo')
    time.sleep(.8)
    assert 'concesion=1' in logevents() and 'inicio=2100' in logevents(),logevents()
    testing=mode not in ('solo','control')
    if testing and mode!='automatico':
        start()
        point=ready()
    if mode=='automatico':
        app.args.al_cargar=True
        app.url+='-inicio'
    reader=sp.Popen([sys.executable,'-u',str(Path(__file__).with_name('lectura.py'))],stdin=sp.PIPE,stdout=sp.PIPE,text=True)
    assert reader.stdout.readline().strip()=='LISTO'
    begin=time.monotonic()
    print(9,file=reader.stdin,flush=True)
    def mark(what): events[what]=round(time.monotonic()-begin,3)
    time.sleep(1.3)
    if mode=='solo': mark('testigo')
    elif mode=='control': mark('control');ctl_name('control')
    elif mode=='automatico':mark('inicio');start()
    else: mark('toque');adb('shell','input','tap',*point)
    if testing:
        time.sleep(3.6)
        result['page']=app.page_report()
        mark('pag_verificada')
        if mode=='regreso':
            mark('fondo');adb('shell','input','keyevent','HOME')
            time.sleep(1.0)
            mark('vuelta');adb('shell','am','start','-W','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-n',app.component)
            time.sleep(1.3)
            result['returned']=app.page_report()
    raw=reader.communicate(input=json.dumps(events)+'\n',timeout=20)[0]
    assert reader.returncode==0,(reader.returncode,mode)
    result['audio']=json.loads(raw)
    result['volume_after']=volume()
    result['focus']=logevents()
    key.write_text(json.dumps(result,indent=2,ensure_ascii=False)+'\n')
    a=result['audio']
    print(mode,'focus',result['focus'],'volume',result['volume_before']==result['volume_after'],{k:a[k] for k in ['coverage_fraction','max_packet_gap_s','median_dbfs','p05_dbfs','minimum_dbfs','drops_3db','drops_6db','sparse']},flush=True)
stop()
t0=float(adb('shell','date','+%s.%3N'))
try: go()
finally:stop()
