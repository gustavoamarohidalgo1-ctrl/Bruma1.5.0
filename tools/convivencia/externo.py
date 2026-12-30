"""Reproductor de referencia de la prueba. Solo la salida virtual del AVD."""
from contextlib import contextmanager
import json
from pathlib import Path
import subprocess
import sys
import time


def volume(adb):
    lines = adb("shell", "dumpsys", "audio").split("- STREAM_MUSIC:", 1)[1].splitlines()[:14]
    return [s.strip() for s in lines
            if any(key in s for key in ("Muted:", "streamVolume:", "Devices:", "Current:"))]


def focus_events(adb, start):
    lines = adb("logcat", "-v", "epoch", "-d", "-s", "ReferenciaBruma:I").splitlines()
    return [s.split("ReferenciaBruma:", 1)[1].strip() for s in lines
            if "ReferenciaBruma:" in s and float(s.split()[0]) >= start]


@contextmanager
def playing(app):
    """Start before the page and observe all focus events up to the end of playback."""
    adb = app.adb
    if (adb("shell", "getprop", "ro.hardware") != "ranchu" or
            adb("emu", "avd", "name").splitlines()[0] not in ("BrumaNuevo", "BrumaClasico", "Bruma16K")):
        raise RuntimeError("Se necesita un emulador de Bruma")
    app.check_release(adb("shell", "dumpsys", "package", app.package))
    for package in (app.package, "lab.testigo", "lab.control"):
        adb("shell", "am", "force-stop", package)
    before = volume(adb)
    start = float(adb("shell", "date", "+%s.%3N"))
    try:
        launch = adb("shell", "am", "start", "-W", "--ez", "laboratorio", "true",
                     "-n", "lab.testigo/.Inicio")
        time.sleep(.8)
        events = focus_events(adb, start)
        if "Status: ok" not in launch or "concesion=1" not in events or "inicio=2100" not in events:
            raise RuntimeError("El reproductor de referencia no obtuvo el foco de audio")

        def report():
            return dict(volume_before=before, volume_after=volume(adb), focus=focus_events(adb, start))
        yield report
    finally:
        adb("shell", "am", "force-stop", "lab.testigo")


class Continuity:
    """Read the same 2100 Hz and 10 ms RMS measurements as the isolated controls."""
    def __init__(self):
        self.worker = subprocess.Popen([sys.executable, "-u", str(Path(__file__).with_name("lectura.py"))],
                                       stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
        if self.worker.stdout.readline().strip() != "LISTO":
            self.worker.terminate()
            self.worker.wait(timeout=5)
            raise RuntimeError("No se inició la captura de referencia")

    def start(self, seconds):
        print(seconds, file=self.worker.stdin, flush=True)

    def report(self, events):
        raw = self.worker.communicate(input=json.dumps(events) + "\n", timeout=20)[0]
        if self.worker.returncode:
            raise RuntimeError("No se completó la medición de continuidad")
        return json.loads(raw)

