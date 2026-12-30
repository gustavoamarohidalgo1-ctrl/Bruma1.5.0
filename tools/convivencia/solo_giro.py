#!/usr/bin/env python3
"""Referencia de 14 s con giro de ida y vuelta y el navegador detenido."""
import argparse
import json
from pathlib import Path
import re
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
if __package__:
    from .externo import Continuity, playing
else:
    from externo import Continuity, playing
from giro_avd import giro
from verificar_apk import require


def rotation(adb, start, landscape):
    deadline = time.monotonic() + 2
    while time.monotonic() < deadline:
        displays = adb("shell", "dumpsys", "window", "displays")
        frame = re.search(r"DisplayFrames w=(\d+) h=(\d+)", displays)
        if frame:
            width, height = int(frame[1]), int(frame[2])
            if min(width, height) > 0 and (width > height) == landscape:
                return dict(width=width, height=height, elapsed=round(time.monotonic()-start, 3))
        time.sleep(.06)
    raise RuntimeError("No se observó la orientación de referencia")


def measure(app):
    def stopped():
        require(not app.adb("shell", "pidof " + app.package + " || true"), "Bruma está en ejecución")
    with playing(app) as report:
        stopped()
        meter = Continuity()
        try:
            begin = time.monotonic()
            meter.start(14)
            time.sleep(.8)
            turns = [rotation(app.adb, begin, False)]
            time.sleep(max(0, begin + 5 - time.monotonic()))
            with giro(app.adb):
                turns.append(rotation(app.adb, begin, True))
                time.sleep(.55)
            turns.append(rotation(app.adb, begin, False))
            stopped()
            time.sleep(max(0, begin + 14.15 - time.monotonic()))
            events = {key:row["elapsed"] for key,row in zip(("initial","landscape","return"),turns)}
            audio = meter.report(events)
            stopped()
            return dict(**report(), audio=audio, rotation=turns, browser_closed=True)
        finally:
            if meter.worker.poll() is None:
                meter.worker.terminate()
                meter.worker.wait(timeout=5)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--salida", type=Path, required=True)
    args = parser.parse_args()
    require(not args.salida.exists(), "Indica una salida nueva")
    import medir_firmada as app
    require(app.package == "app.bruma.browser.prueba", "Se necesita la edición de prueba")
    # playing() restricts playback to the named ranchu lab images.
    system = int(app.adb("shell", "getprop", "ro.build.version.release"))
    path = app.adb("shell", "pm", "path", app.package).splitlines()[0].split(":",1)[1]
    digest = app.adb("shell", "sha256sum", path).split()[0]
    result = measure(app)
    result.update(android=system, package=app.package, sha256=digest)
    args.salida.parent.mkdir(parents=True, exist_ok=True)
    args.salida.write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n")
    require(result["volume_before"] == result["volume_after"] and
            result["focus"] == ["concesion=1","inicio=2100"] and
            not result["audio"]["sparse"] and result["audio"]["median_dbfs"] > -60,
            "La referencia de reproducción se interrumpió o faltan datos")
    print("Referencia con giro · tramos de 10 ms bajo el umbral", result["audio"]["rms_10ms_drops"])


if __name__ == "__main__":
    main()
