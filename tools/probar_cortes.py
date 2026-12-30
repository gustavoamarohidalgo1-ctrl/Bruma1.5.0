#!/usr/bin/env python3
"""Interrumpe el proceso debug al confirmar el borrado y lo reabre con un enlace externo."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import time
from xml.etree import ElementTree as ET

from sonda_local import count_requests
from verificar_apk import require

TARGET = "app.bruma.browser.debug"
SERIAL = os.environ.get("ANDROID_SERIAL", "")


def adb(*args):
    return subprocess.check_output(["adb", "-s", SERIAL, *args], text=True).strip()


def settings():
    files = adb("shell", "run-as", TARGET, "ls", "shared_prefs").splitlines()
    # SharedPreferences restores its backup first if the operation was interrupted.
    backup = "bruma.xml.bak" in files
    filename = "shared_prefs/" + ("bruma.xml.bak" if backup else "bruma.xml")
    raw = adb("exec-out", "run-as", TARGET, "cat", filename)
    return backup, {node.get("name"): node for node in ET.fromstring(raw)}


def cut(index):
    start = float(adb("shell", "date", "+%s.%3N"))
    result = adb("shell", "am", "instrument", "-w", "--no-window-animation", "-e", "lab", "fase-avd-efimera",
                 "-e", "class", "app.bruma.browser.WipeCutTest#atAcceptance",
                 TARGET + ".test/androidx.test.runner.AndroidJUnitRunner")
    require("OK (" not in result and "AssertionError" not in result and
            any(x in result.lower() for x in ("crash", "died", "instrumentation_failed")),
            "El proceso no se cortó como estaba previsto")
    logs = [s.split("BrumaFase:", 1)[1].strip()
            for s in adb("logcat", "-v", "epoch", "-d", "-s", "BrumaFase:I").splitlines()
            if "BrumaFase:" in s and float(s.split()[0]) >= start]
    require(len(logs) == 2 and logs[0] == "semilla=150" and logs[1].startswith("guardadoUs="),
            "No se recibió el instante de aceptación")
    backup, tags = settings()
    intact = tags["wipePending"].get("value") == "true" and bool(tags["wipeId"].text)
    absent = all(key not in tags for key in ("tabs", "active", "allow", "allowTrackers"))
    require(intact and absent, "La solicitud o el retiro de datos no quedaron guardados")
    return dict(trial=index, accepted=intact, removed=absent, backup=backup,
                confirmation_us=int(logs[1].split("=")[1]))


def reopen():
    # The seeded URL and the incoming URL share the instrumented loopback port.
    # Probe it independently from Android before attributing a zero count to Bruma.
    with count_requests(adb, 18767) as (port, hits):
        adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW", "-d",
            f"http://127.0.0.1:{port}/entrada", "-n", TARGET + "/app.bruma.browser.BrowserActivity")
        until = time.monotonic() + 35
        while time.monotonic() < until:
            time.sleep(.35)
            try:
                backup, tags = settings()
            except (subprocess.CalledProcessError, ET.ParseError):
                continue  # File replacement can race the independent read.
            if not backup and "wipePending" not in tags and "wipeId" not in tags:
                break
        else:
            raise RuntimeError("Sigue pendiente el borrado tras reiniciar")
        time.sleep(1.2)
        require(bool(adb("shell", "pidof", TARGET)), "Se cerró la app al reanudar el borrado")
        adb("shell", "input", "keyevent", "HOME")
        time.sleep(.8)
        _, tags = settings()
        session = tags["tabs"].text if "tabs" in tags else ""
        require(not any(path in session for path in ("/entrada", "/solo-marcador"))
                and "allow" not in tags and "allowTrackers" not in tags and not hits["page"],
                "La sesión anterior o el enlace entrante reaparecieron")
        return dict(resumed=True, control_request_status=200, navigation_requests=hits["page"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--salida", type=Path, required=True)
    output = parser.parse_args().salida
    require(bool(re.fullmatch(r"emulator-\d+", SERIAL)), "Selecciona un emulador desechable")
    name = adb("emu", "avd", "name").splitlines()[0]
    require(name in ("BrumaNuevo", "BrumaClasico", "Bruma16K") and
            adb("shell", "getprop", "ro.hardware") == "ranchu", "Se necesita un AVD de laboratorio")
    require(not output.exists(), "Indica una salida nueva")
    output.parent.mkdir(parents=True, exist_ok=True)
    report = []
    for index in range(1, 6):
        row = cut(index)
        report.append(row)
        output.write_text(json.dumps(report, indent=2) + "\n")
        row.update(reopen())
        output.write_text(json.dumps(report, indent=2) + "\n")
        print(name, index, "Borrado confirmado antes del corte y reanudado sin abrir páginas.", flush=True)


if __name__ == "__main__":
    main()
