"""Reparto de mandos multimedia en una prueba local. Solo emuladores privados del ensayo."""
import sys,os,subprocess as sp,time,json,re
from pathlib import Path
sys.path.insert(0,str(Path.cwd()/'tools'))
import medir_firmada as app
adb=app.adb
serial=app.serial
if not __debug__: raise SystemExit("Ejecuta las verificaciones sin -O")
mode=sys.argv[1]
assert mode in ['solo','normal','privada']
assert serial.startswith('emulator-') and adb('shell','getprop','ro.hardware')=='ranchu'
name=adb('emu','avd','name').splitlines()[0]
assert name in ['BrumaNuevo','BrumaClasico','Bruma16K']
out=Path(os.environ['BRUMA_KEYS_OUTPUT'])
out.mkdir(parents=True,exist_ok=True)
key=out/(name+'-'+mode+'.json')
if key.exists(): raise FileExistsError(key)
digest=adb('shell','sha256sum',adb('shell','pm','path',app.package).split(':',1)[1]).split()[0]
assert digest==json.loads((out.parent/'apk-local.json').read_text())['sha256']
def ctl_name(which):
    return adb('shell','am','start','-W','--ez','laboratorio','true','-n','lab.'+which+'/.Inicio')
def volume():
    data=adb('shell','dumpsys','audio').split('- STREAM_MUSIC:',1)[1].splitlines()[:14]
    return [s.strip() for s in data if any(k in s for k in ('Muted:','streamVolume:','Devices:','Current:'))]
def stop():
    for p in ('lab.receptor','lab.testigo','lab.control',app.package):adb('shell','am','force-stop',p)
def logevents():
    lines=adb('logcat','-v','epoch','-d','-s','MandosBruma:I').splitlines()
    return [s.split('MandosBruma:',1)[1].strip() for s in lines if 'MandosBruma:' in s and float(s.split()[0])>=t0]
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
def sesiones():
    data=adb('shell','cmd','media_session','list-sessions')
    return dict(receptor='lab.receptor' in data,bruma=app.package in data)
def go():
    result={'avd':name,'android':adb('shell','getprop','ro.build.version.release'),'apk':digest,'mode':mode}
    result['volume_before']=volume()
    assert 'Status: ok' in ctl_name('receptor')
    time.sleep(1)
    assert 'concesion=1' in logevents() and 'inicio=2100' in logevents()
    result['lista_inicial']=sesiones()
    assert result['lista_inicial']['receptor']
    if mode!='solo':
        start()
        point=ready()
        adb('shell','input','tap',*point)
        time.sleep(3.1)
        result['pagina_antes']=app.page_report()
    result['lista_activa']=sesiones()
    checks=[]
    for which in ('pause','play','play-pause','play-pause'):
        prior=len(logevents())
        adb('shell','cmd','media_session','dispatch',which)
        time.sleep(.92)
        checks.append([which,logevents()[prior:]])
    result['acciones']=checks
    result['lista_final']=sesiones()
    if mode!='solo':result['pagina_despues']=app.page_report(since=result['pagina_antes']['player'][11])
    result['volume_after']=volume()
    result['eventos']=logevents()
    key.write_text(json.dumps(result,indent=2,ensure_ascii=False)+'\n')
    print(name,mode,result['lista_activa'],checks,flush=True)
stop()
t0=float(adb('shell','date','+%s.%3N'))
try: go()
finally:stop()
