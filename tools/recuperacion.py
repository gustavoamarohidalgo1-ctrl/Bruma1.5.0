#!/usr/bin/env python3
"""Two isolated processes. Requires installed debug and test packages plus the local fixture."""
import os
import subprocess as sp

serial = os.environ.get("ANDROID_SERIAL","")
if not serial.startswith("emulator-"):
    raise SystemExit("Usa un emulador de pruebas desechable.")


def adb(*args):
    return sp.check_output(["adb","-s",serial,*args],text=True).strip()


if adb("shell","getprop","ro.hardware") != "ranchu":
    raise SystemExit("Solo se permite un emulador de pruebas.")
adb("reverse","tcp:18766","tcp:18766")
for step in ("seed","reopen"):
    adb("shell","am","force-stop","app.bruma.browser.debug")
    start = float(adb("shell","date","+%s.%3N"))
    result = adb("shell","am","instrument","-w","-e","fixture","true","-e","recovery",step,
                 "-e","class","app.bruma.browser.RecoveryTest#acrossProcesses",
                 "app.bruma.browser.debug.test/androidx.test.runner.AndroidJUnitRunner")
    print(result,flush=True)
    if "OK (1 test)" not in result:
        raise SystemExit("Error al verificar la recuperación. Fase "+step)
    logged = [x.split("BrumaCheck: ")[-1] for x in adb("logcat","-v","epoch","-d","-s","BrumaCheck:I").splitlines()
              if ("BrumaCheck: "+step.upper()+" ") in x and float(x.split()[0])>=start]
    if len(logged) != 1:
        raise SystemExit("No se encontró el resultado de esta ejecución.")
    print(logged[0],flush=True)
