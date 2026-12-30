"""Compara la interfaz nativa con el tamaño normal y texto grande. Solo AVD de ensayo."""
import argparse
from contextlib import nullcontext
from giro_avd import giro
import json
import os
from pathlib import Path
import re
import subprocess as sp
import time

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument("--salida",type=Path,required=True)
parser.add_argument("--horizontal",action="store_true",help="Repite las tres escalas con el AVD girado un cuarto de vuelta")
parser.add_argument("--tableta", action="store_true",
                    help="Mide las tres escalas en una ventana de 800 × 1280 dp")
args=parser.parse_args()
out=args.salida
if out.exists():
    raise SystemExit("Se necesita un archivo de resultados nuevo")
serial=os.environ['ANDROID_SERIAL']
if not re.fullmatch(r'emulator-\d+',serial):
    raise SystemExit("Selecciona un emulador desechable")

def adb(*args):
    return sp.check_output(['adb','-s',serial,*args],text=True).strip()

avd=adb('emu','avd','name').splitlines()[0]
legacy = avd=='BrumaAntiguo' and adb('shell','getprop','ro.build.version.sdk')=='30'
if (not legacy and avd not in ('BrumaNuevo','BrumaClasico','Bruma16K')) or adb('shell','getprop','ro.hardware')!='ranchu':
    raise SystemExit("Esta prueba de escala solo se permite en los AVD de Bruma")
prior=adb('shell','settings','get','system','font_scale')
size=adb('shell','wm','size')
override=re.search(r'Override size: (\d+x\d+)',size)
density_report=adb('shell','wm','density')
density=int(re.findall(r'\d+',density_report)[-1])
override_density=re.search(r'Override density: (\d+)',density_report)
# Android 11 caps the requested width at twice the panel width. On the
# 864 px AVD, 1800 px becomes 1728. Keep the requested dp at a lower dpi.
tablet_dpi = legacy and args.tableta and 5*density > 2*int(re.search(r'Physical size: (\d+)x',size)[1])
if tablet_dpi:
    density=320
# wm size recibe píxeles físicos. Verificamos el ancho en dp leído por
# la propia actividad después del cambio de tamaño y de orientación.
if args.tableta:
    w,h = 5*density,8*density
else:
    w,h = 2*density,4*density
result={}
with (giro(adb, display=True) if args.horizontal else nullcontext()) as landscape:
    try:
        if tablet_dpi:
            adb('shell','wm','density',str(density))
        for tag,factor in [('normal','1.0'),('grande','1.5'),('maxima','2.0')]:
            adb('shell','wm','size','reset' if tag=='normal' and not args.tableta else f'{w}x{h}')
            adb('shell','settings','put','system','font_scale',factor)
            time.sleep(1.3)
            if args.horizontal and (legacy or adb('shell','wm','user-rotation')!='lock 1'):
                # Resizing or ending an instrumentation run can reset the lock.
                # Each row below still has to match the measured landscape width.
                landscape()
                time.sleep(.6)
            start=float(adb('shell','date','+%s.%3N'))
            status=adb('shell','am','instrument','-w','--no-window-animation','-e','fixture','true','-e','class',
                'app.bruma.browser.InterfaceTest','app.bruma.browser.debug.test/androidx.test.runner.AndroidJUnitRunner')
            rows=[dict(re.findall(r'(\w+)=([\w.]+)',line.split('BrumaCheck: UI ')[1]))
                  for line in adb('logcat','-v','epoch','-d','-s','BrumaCheck:I').splitlines()
                  if 'BrumaCheck: UI ' in line and float(line.split()[0])>=start]
            print(tag,status,flush=True)
            result[tag]=rows
            out.parent.mkdir(parents=True,exist_ok=True)
            out.write_text(json.dumps(result,indent=2)+'\n')
            if args.tableta:
                width = 1280 if args.horizontal else 800
            else:
                width=(853 if tag=='normal' else 640) if args.horizontal else (384 if tag=='normal' else 320)
            if 'OK (1 test)' not in status or len(rows)!=18 or any(
                float(item['scale'])!=float(factor) or int(item['width'])!=width or
                int(item['issues'])!=0 for item in rows):
                raise SystemExit('La interfaz requiere revisión')
    finally:
        try:
            adb('shell','wm','size',override[1] if override else 'reset')
        finally:
            try:
                if tablet_dpi:
                    adb('shell','wm','density',override_density[1] if override_density else 'reset')
            finally:
                if prior=='null':
                    adb('shell','settings','delete','system','font_scale')
                else:
                    adb('shell','settings','put','system','font_scale',prior)
