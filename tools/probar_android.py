#!/usr/bin/env python3
"""Ejecuta las pruebas funcionales del paquete debug y conserva un informe sin direcciones."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess as sp

from sonda_local import fixture_ready

parser=argparse.ArgumentParser()
parser.add_argument("--salida",type=Path,required=True)
parser.add_argument("--en-linea",action="store_true",help="Consulta también las tres fuentes de filtros por HTTPS")
args=parser.parse_args()
serial=os.environ.get("ANDROID_SERIAL","")
if not serial.startswith('emulator-'):
    raise SystemExit("Selecciona un emulador desechable mediante ANDROID_SERIAL.")


def adb(*parts):
    return sp.check_output(['adb','-s',serial,*parts],text=True).strip()


def prop(name):
    return adb('shell','getprop',name)


def run(*parts):
    start=float(adb("shell","date","+%s.%3N"))
    result=adb("shell","am","instrument","-w","--no-window-animation","-e","fixture","true",
               *parts,"app.bruma.browser.debug.test/androidx.test.runner.AndroidJUnitRunner")
    print(result,flush=True)
    count=re.search(r"OK \((\d+) tests?\)",result)
    if not count:
        raise SystemExit("Falló la prueba instrumental")
    records=[line for line in adb("logcat","-d","-v","epoch","-s","TestRunner:I","BrumaCheck:I").splitlines()
             if re.match(r"^\s*[0-9]+\.[0-9]+",line) and float(line.split()[0])>=start]
    tests=[]
    checks=[]
    for line in records:
        completed=re.search(r"TestRunner: finished: (\w+)\(app\.bruma\.browser\.(\w+)\)",line)
        if completed:
            tests.append(completed.group(2)+"."+completed.group(1))
        if "BrumaCheck: " in line:
            checks.append(line.split("BrumaCheck: ")[-1])
        if "assumption failed:" in line:
            raise SystemExit("Hay pruebas omitidas por requisitos pendientes")
    if len(set(tests))!=int(count.group(1)):
        raise SystemExit("Faltan registros de ejecución en el emulador")
    return dict(passed=len(tests),failed=0,tests=tests,observations=checks)


if prop('ro.hardware')!='ranchu':
    raise SystemExit("La prueba solo admite emuladores.")
for port in (18766,18767):
    adb('reverse',f'tcp:{port}',f'tcp:{port}')
print("Ruta local /start disponible en el intento",fixture_ready(adb),flush=True)
provider=next((s.strip() for s in adb("shell","dumpsys","webviewupdate").splitlines()
               if "Current WebView package" in s), "unknown")
info=dict(android=prop("ro.build.version.release"),api=int(prop("ro.build.version.sdk")),
          abi=prop("ro.product.cpu.abi"),provider=provider)
print(info,flush=True)
info["functional"]=run("-e","notAnnotation","app.bruma.browser.Diagnostic")
args.salida.parent.mkdir(exist_ok=True,parents=True)
args.salida.write_text(json.dumps(info,indent=2)+"\n")
if args.en_linea:
    info["network"]=run("-e","live","true","-e","class","app.bruma.browser.ShieldsTest#livePublisherCheck")
    args.salida.write_text(json.dumps(info,indent=2)+"\n")
