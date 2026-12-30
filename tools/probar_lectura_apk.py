#!/usr/bin/env python3
"""Prueba lectura, giro, regreso y pausa en el APK optimizado de un AVD desechable.
La página sintética informa solo del estado de su vídeo. No usa capturas de pantalla.
"""
import argparse
from collections import Counter, deque
from contextlib import contextmanager, nullcontext
from http.server import ThreadingHTTPServer
import json
from pathlib import Path
import secrets
import subprocess
import tempfile
from threading import Thread
import time
from urllib.parse import urlsplit

from convivencia.externo import Continuity, playing
from giro_avd import giro
import medir_firmada as app
from salida_pcm import prepare
import sitio_video
from verificar_apk import require

DURATION = 14


def without_audio(source):
    """Remux the same synthetic video packets without its 730 Hz audio track."""
    with tempfile.TemporaryDirectory(prefix="bruma-sin-audio-") as folder:
        original = Path(folder) / "original.mp4"
        silent = Path(folder) / "silencioso.mp4"
        original.write_bytes(source)
        base = ["ffmpeg", "-nostdin", "-v", "error"]
        video = ["-map", "0:v:0", "-c:v", "copy", "-an"]
        subprocess.run([*base, "-i", original, *video, "-movflags", "+faststart", silent], check=True)

        def streams(path):
            return subprocess.check_output(["ffprobe", "-v", "error", "-show_entries", "stream=codec_type",
                                            "-of", "csv=p=0", path], text=True).splitlines()

        def check(path):
            line = subprocess.check_output([*base, "-i", path, *video, "-f", "hash", "-hash", "sha256", "-"],
                                           text=True).strip()
            require(line.startswith("SHA256=") and len(line) == 71, "No se pudo confirmar el vídeo")
            return line[7:].lower()

        require(streams(original) == ["video", "audio"] and streams(silent) == ["video"],
                "La referencia debe conservar solo la imagen")
        before, after = check(original), check(silent)
        require(before == after, "Los fotogramas de referencia cambiaron")
        return silent.read_bytes(), dict(original_video_sha256=before, reference_video_sha256=after,
                                         original_audio_streams=1, reference_audio_streams=0)


@contextmanager
def article(silent_reference=False):
    key = str(secrets.randbelow(10**15) + 10**15)
    samples = deque(maxlen=400)
    loads = Counter()
    sitio_video.media = sitio_video.make_video()
    reference = None
    if silent_reference:
        sitio_video.media, reference = without_audio(sitio_video.media)
    html = (sitio_video.article("articulo-video") + """
    <script>
    const field = document.querySelector('input');
    field.value = "synthetic";
    let pauses = 0;
    v.addEventListener('pause', () => pauses++);
    setInterval(() => {
        const b = document.getElementById('jugar').getBoundingClientRect();
        const state = [v.currentTime, v.paused, v.muted, v.volume, pauses, field.value === "synthetic",
            Math.round((b.left+b.width/2)*devicePixelRatio),
            Math.round((b.top+b.height/2)*devicePixelRatio), innerWidth, innerHeight, scrollY];
        fetch('/status-TICKET', {credentials:'omit', method:'POST',
            body:JSON.stringify(state)}).catch(()=>{});
    }, 180);
    </script>""".replace("TICKET", key)).encode()

    class Server(sitio_video.Server):
        def do_GET(self):
            path = urlsplit(self.path).path
            if path == "/read-" + key:
                loads['document'] += 1
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Cache-Control", "no-store")
                self.send_header("Content-Length", str(len(html)))
                self.end_headers()
                self.wfile.write(html)
                return
            if path in ('/es.vtt', '/en.vtt', '/estable', '/cine'):
                loads['unexpected'] += 1
            super().do_GET()

        def do_POST(self):
            size = int(self.headers.get("Content-Length", "0"))
            if self.path != "/status-" + key or self.headers.get('Origin') != origin or not 0 < size <= 200:
                self.send_error(400)
                return
            state = json.loads(self.rfile.read(size))
            if len(state) == 11:
                samples.append((time.monotonic(), state))
            self.send_response(204)
            self.end_headers()

    with ThreadingHTTPServer(("127.0.0.1", 0), Server) as server:
        port = int(app.adb("reverse", "tcp:0", "tcp:" + str(server.server_port)))
        origin = f"http://127.0.0.1:{port}"
        app.url = origin + "/read-" + key
        Thread(target=server.serve_forever, daemon=True).start()
        try:
            yield samples, loads, reference
        finally:
            app.adb("shell", "am", "force-stop", app.package)
            server.shutdown()
            app.adb("reverse", "--remove", f"tcp:{port}")


def point(nodes, label):
    for node in reversed(nodes):
        if label in (node.get("text"), node.get("content-desc")):
            return app.center(node)
    raise RuntimeError("Falta el control · " + label)


def tap(xy):
    app.adb("shell", "input", "tap", *xy)
    time.sleep(.39)


def positions(samples, private):
    app.adb("shell", "am", "force-stop", app.package)
    if private:
        app.open_private()
    else:
        app.adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW", "-d", app.url, "-n", app.component)
    time.sleep(1)
    nodes = app.nodes()
    require(samples and app.secure_window() == private, "No se ha abierto la página de prueba")
    web = next(n for n in nodes if n.get('class') == 'android.webkit.WebView')
    x, y, right, bottom = app.bounds(web)
    dx, dy = samples[-1][1][6:8]
    require(0 < dx < right-x and 0 < dy < bottom-y, "Reproductor fuera de pantalla")
    menu = point(nodes, "Menú")
    tap(menu)
    controls = app.nodes()
    read = point(controls, "Modo de lectura")
    pause = point(controls, "Pausar vídeos")
    app.adb("shell", "input", "keyevent", "BACK")
    time.sleep(.4)
    return (str(x+dx), str(y+dy)), menu, read, pause


def trial(samples, loads, external, private, by_packet=False):
    play, menu, read, pause = positions(samples, private)
    meter = Continuity() if external else prepare(app.serial)
    require(meter is not None, "Se necesita el lector de audio del emulador")
    clock = None
    events, rotations = {}, []
    try:
        if not external:
            clock = app.start_clock()
        time.sleep(.7)
        start = time.monotonic()
        meter.start(DURATION)

        def mark(name):
            events[name] = round(time.monotonic()-start, 3)

        def orientation(landscape):
            since = time.monotonic()
            while time.monotonic()-since < 1.9:
                stamp, state = samples[-1]
                width, height = state[8:10]
                if stamp >= since and min(width, height) > 0 and (width > height) == landscape:
                    secure = app.secure_window()
                    require(secure == private, "La ventana cambió de protección")
                    rotations.append(dict(width=width, height=height, secure=secure,
                                          elapsed=round(stamp-start, 3), position=state[0]))
                    return
                time.sleep(.06)
            raise RuntimeError("No llegó el cambio de orientación")

        time.sleep(.75)
        mark("play")
        tap(play)
        time.sleep(.8)
        require(samples[-1][1][0] > .2 and not samples[-1][1][1], "El vídeo no avanza")
        tap(menu)
        mark("reader")
        tap(read)
        labels = app.nodes(compressed=True)
        point(labels, "Cartas desde el río")
        point(labels, "Índice y enlaces")
        point(labels, "Ajustar lectura")
        require(not any(n.get("class") == "android.webkit.WebView" for n in labels),
                "La página de fondo sigue accesible")
        mark("native")
        orientation(False)
        with giro(app.adb):
            orientation(True)
            time.sleep(.55)
        orientation(False)
        time.sleep(.55)
        mark("return")
        app.adb("shell", "input", "keyevent", "BACK")
        time.sleep(.65)
        tap(menu)
        mark("pause")
        tap(pause)
        deadline = time.monotonic()+1.8
        while time.monotonic() < deadline and not samples[-1][1][1]:
            time.sleep(.06)
        require(samples[-1][1][1] and samples[-1][1][4] == 1, "No se confirmó la pausa del vídeo")
        mark("paused")
        require(events["paused"] <= DURATION-1.5, "La acción terminó fuera de la ventana de prueba")
        time.sleep(max(0, start+DURATION+.15-time.monotonic()))
        audio = (meter.report(events) if external else
                 meter.report([730], events, origin=start if by_packet else None))
        if clock:
            require("OK (1 test)" in clock.communicate(timeout=35)[0], "Fallo del reloj de prueba")
        rows = [(stamp-start, row) for stamp, row in list(samples) if start <= stamp <= start+DURATION]
        reading = [row for t, row in rows if events["reader"] <= t <= events["return"]]
        stopped = [row for t, row in rows if t >= events["paused"]]
        require(loads == {"document": 1} and len(reading) >= 8 and len(stopped) >= 5,
                "Recarga, petición o muestreo inesperados")
        require(all(row[2:4] == [True, 0] and row[5] for _, row in rows), "Cambió el silencio o el formulario")
        require(all(not row[1] and row[4] == 0 for row in reading), "La lectura alteró la reproducción")
        elapsed = reading[-1][0]-reading[0][0]
        delta = max(row[0] for row in stopped)-min(row[0] for row in stopped)
        require(elapsed > 1 and delta < .05 and all(row[1] and row[4] == 1 for row in stopped),
                "La reproducción no avanzó con el lector o se reanudó sola")
        require(rows[0][1][10] == rows[-1][1][10] and app.secure_window() == private, "Cambió la página")
        finished = app.nodes()
        point(finished, "Menú")
        require(any(n.get("class") == "android.webkit.WebView" for n in finished), "No regresó a la web")
        result = dict(observations=len(rows), reading_samples=len(reading), paused_samples=len(stopped),
                      advance_seconds=round(elapsed, 3), paused_drift_seconds=round(delta, 4),
                      during=reading[0][:6], before_return=reading[-1][:6], paused=stopped[-1][:6],
                      loads=loads, scroll_restored=True, native_reader=True, rotation=rotations)
        if external:
            result.update(external(), audio=audio)
        else:
            result["pcm"] = audio
        return result
    finally:
        if meter.worker.poll() is None:
            meter.worker.terminate()
            meter.worker.wait(timeout=5)
        if clock and clock.poll() is None:
            clock.communicate(timeout=35)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--salida", type=Path, required=True)
    parser.add_argument("--privada", action="store_true")
    parser.add_argument("--por-etapas", action="store_true",
                        help="Agrupa las muestras por la marca de tiempo de cada paquete del emulador")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--otra-app", action="store_true")
    mode.add_argument("--sin-audio", action="store_true",
                      help="Repite el recorrido sin pista sonora, manteniendo los mismos fotogramas")
    opts = parser.parse_args()
    if opts.por_etapas and opts.otra_app:
        parser.error("El desglose corresponde a una reproducción sin otras aplicaciones")
    require(app.adb("shell", "getprop", "ro.hardware") == "ranchu" and app.adb("emu", "avd", "name").splitlines()[0]
            in ("BrumaNuevo", "BrumaClasico", "Bruma16K"), "Se necesita un emulador de Bruma")
    require(not opts.salida.exists(), "Indica una salida nueva")
    app.check_release(app.adb("shell", "dumpsys", "package", app.package))
    apk = app.adb("shell", "pm", "path", app.package).splitlines()[0].split(":", 1)[1]
    digest = app.adb("shell", "sha256sum", apk).split()[0]
    concurrent = playing(app) if opts.otra_app else nullcontext()
    with article(opts.sin_audio) as (samples, loads, reference), concurrent as external:
        data = trial(samples, loads, external, opts.privada, opts.por_etapas)
        if reference:
            data["reference"] = reference
    data.update(package=app.package, sha256=digest, private=opts.privada,
                android=int(app.adb("shell", "getprop", "ro.build.version.release")))
    opts.salida.parent.mkdir(exist_ok=True, parents=True)
    opts.salida.write_text(json.dumps(data, indent=2)+"\n")
    if opts.otra_app:
        audio = data["audio"]
        require(not audio["sparse"] and data["volume_before"] == data["volume_after"]
                and data["focus"] == ["concesion=1", "inicio=2100"] and audio["median_dbfs"] > -60,
                "Se perdió la referencia externa o el foco")
    else:
        audio = data["pcm"]
        require(not audio["sparse"] and audio["peak_dbfs"] < -65 and audio["signal_dbfs"]["730"] < -75,
                "Medición insuficiente o tono detectado")
    print("Lector y pausa · avance", data['advance_seconds'], "s · deriva", data['paused_drift_seconds'], "s")


if __name__ == "__main__":
    main()
