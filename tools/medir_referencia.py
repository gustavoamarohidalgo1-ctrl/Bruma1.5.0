#!/usr/bin/env python3
"""Repite las dos capturas de 72 s sin reproductores, con y sin el navegador activo."""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile
import time

import medir_firmada as app
from audio_metrics import capture
from salida_pcm import prepare
from verificar_apk import require

DURATION = 72
FREQUENCIES = (537, 730, 953, 1191)
URL = "http://127.0.0.1:18767/estable"


def confirm(static):
    if static:
        visible = app.adb("shell", "dumpsys", "activity", "activities")
        require(any("topResumedActivity=" in row and app.package + "/" in row
                    for row in visible.splitlines()), "Bruma salió del primer plano")
    else:
        pid = subprocess.run(["adb", "-s", app.serial, "shell", "pidof", app.package], capture_output=True)
        require(pid.returncode == 1 and not pid.stdout.strip() and not pid.stderr.strip(),
                "No se confirmó la ausencia del navegador")


def check_page():
    require(not app.secure_window() and any(n.get("content-desc") == "Editar dirección, " + URL
                                           for n in app.nodes()), "Falta la página local estática")


def measure(static):
    app.adb("shell", "am", "force-stop", app.package)
    app.adb("shell", "input", "keyevent", "HOME")
    if static:
        app.adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW", "-d", URL, "-n", app.component)
        time.sleep(1.4)
        check_page()
    confirm(static)
    direct = prepare(app.serial)
    require(direct is not None, "Falta el lector autenticado de salida virtual")
    clock = app.start_clock()
    with tempfile.TemporaryDirectory(prefix="bruma-referencia-") as folder:
        dest = Path(folder) / "referencia.webm"
        start = time.monotonic()
        direct.start(DURATION)
        app.adb("emu", "screenrecord", "start", "--size", "270x600", "--fps", "6", "--time-limit",
                str(DURATION), str(dest))
        seen = []
        for index in range(9):
            time.sleep(max(0, start + 5 + index * 8 - time.monotonic()))
            confirm(static)
            seen.append(round(time.monotonic() - start, 3))
        events = {"first": seen[0], "last": seen[-1]}
        time.sleep(max(0, start + DURATION + 1 - time.monotonic()))
        result = capture(dest, FREQUENCIES, DURATION, events)
        result["pcm_s16"] = direct.report(FREQUENCIES, events)
    require("OK (1 test)" in clock.communicate(timeout=35)[0], "Falló el reloj de ceros")
    confirm(static)
    if static:
        check_page()
    result.update(zero_clock=True, checks_s=seen, static=static)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--salida", required=True, type=Path)
    args = parser.parse_args()
    require(app.adb("shell", "getprop", "ro.hardware") == "ranchu" and
            app.adb("emu", "avd", "name").splitlines()[0] in ("BrumaNuevo", "Bruma16K", "BrumaClasico"),
            "Solo para emuladores aislados de Bruma")
    app.check_release(app.adb("shell", "dumpsys", "package", app.package))
    apk = app.adb("shell", "pm", "path", app.package).splitlines()[0].split(":", 1)[1]
    sha = app.adb("shell", "sha256sum", apk).split()[0]
    app.adb("reverse", "tcp:18767", "tcp:18767")
    out = args.salida
    out.parent.mkdir(parents=True, exist_ok=True)
    require(not out.exists(), "Se necesita un archivo de resultados nuevo")
    data = dict(android=int(app.adb("shell", "getprop", "ro.build.version.release").split(".")[0]),
                package=app.package, sha256=sha, incomplete=[])
    app.args.continuo = True  # El mismo flujo de ceros que en medir_firmada.py --continuo.
    for key, static in [("longClosed", False), ("longStatic", True)]:
        for attempt in range(2):
            print("Midiendo", key, "· intento", attempt + 1, flush=True)
            sample = measure(static)
            streams = [sample, sample["pcm_s16"]]
            if any(s["sparse"] for s in streams):
                data["incomplete"].append(sample)
            else:
                data[key] = sample
            out.write_text(json.dumps(data, indent=2) + "\n")
            print([(s["peak_dbfs"], s["coverage_fraction"]) for s in streams], flush=True)
            require(all(s["peak_dbfs"] < -65 and max(s["signal_dbfs"].values()) < -75 for s in streams),
                    "Señal inesperada en la referencia")
            if key in data:
                break
        require(key in data, "No se obtuvo cobertura suficiente")


if __name__ == "__main__":
    main()
