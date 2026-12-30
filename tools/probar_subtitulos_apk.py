#!/usr/bin/env python3
"""Elige una pista en el APK optimizado mediante su interfaz. Solo para un AVD desechable."""
import argparse
from collections import Counter, deque
from contextlib import nullcontext
from http.server import ThreadingHTTPServer
import json
from pathlib import Path
import secrets
import subprocess
from threading import Thread
import time
from urllib.parse import urlsplit

import medir_firmada as app
from convivencia.externo import Continuity, playing
from salida_pcm import prepare
from giro_avd import giro
import sitio_video
from verificar_apk import require


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--salida", type=Path, required=True)
    parser.add_argument("--privada", action="store_true")
    parser.add_argument("--giro", action="store_true", help="Gira la pantalla y vuelve con la pista activa")
    parser.add_argument("--otra-app", action="store_true", help="Mide la continuidad de lab.testigo al elegir la pista y girar")
    opts = parser.parse_args()
    if opts.otra_app:
        opts.giro = True
    duration = 9 if opts.otra_app else 8
    require(app.adb("shell", "getprop", "ro.hardware") == "ranchu", "Se necesita un emulador")
    require(not opts.salida.exists(), "Indica una salida nueva")
    opts.salida.parent.mkdir(parents=True, exist_ok=True)
    app.check_release(app.adb("shell", "dumpsys", "package", app.package))
    apk = app.adb("shell", "pm", "path", app.package).splitlines()[0].split(":", 1)[1]
    digest = app.adb("shell", "sha256sum", apk).split()[0]
    key = str(secrets.randbelow(10**15) + 10**15)
    samples = deque(maxlen=150)
    requests = Counter()
    coordinates = deque(maxlen=1)
    viewport = deque(maxlen=1)
    sitio_video.media = sitio_video.make_video()
    # Only this synthetic site reports its own player state. No cue text is read.
    page = (sitio_video.video("cine", key) + """
    <script>
    setInterval(() => {
        const track = v.textTracks[0];
        const b = document.getElementById('jugar').getBoundingClientRect();
        const status = [v.currentTime, v.paused, v.muted, v.volume, track.mode,
            track.activeCues?.length || 0, v.textTracks[1].mode,
            Math.round((b.left+b.width/2)*devicePixelRatio),
            Math.round((b.top+b.height/2)*devicePixelRatio), innerWidth, innerHeight];
        fetch('/estado-TICKET', {credentials:'omit', method:'POST',
            body:JSON.stringify(status)}).catch(()=>{});
    }, 300);
    </script>""".replace("TICKET", key)).encode()

    class Server(sitio_video.Server):
        def do_GET(self):
            path = urlsplit(self.path).path
            if path == "/muestra-" + key:
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Cache-Control", "no-store")
                self.send_header("Content-Length", str(len(page)))
                self.end_headers()
                self.wfile.write(page)
                return
            if path in ("/es.vtt", "/en.vtt"):
                requests[path] += 1
            super().do_GET()

        def do_POST(self):
            size = int(self.headers.get("Content-Length", "0"))
            if (self.path != "/estado-" + key or self.headers.get("Origin") != origin
                    or not 0 < size < 180):
                self.send_error(400)
                return
            values = json.loads(self.rfile.read(size))
            coordinates.append(values[7:9])
            viewport.append((time.monotonic(), values[9:11]))
            samples.append((time.monotonic(), values[:7]))
            self.send_response(204)
            self.end_headers()

    def point(nodes, label):
        for node in nodes:
            if label in (node.get("text"), node.get("content-desc")):
                return app.center(node)
        raise RuntimeError("Falta un control del navegador · " + label)

    def tap(xy):
        app.adb("shell", "input", "tap", *xy)
        time.sleep(.35)

    def picture(tag):
        if not opts.privada:
            img = subprocess.check_output(["adb", "-s", app.serial, "exec-out", "screencap", "-p"])
            require(img.startswith(b"\x89PNG"), "Falta la captura normal")
            opts.salida.with_name(tag + ".png").write_bytes(img)

    def observe(landscape, after):
        deadline = time.monotonic() + 1.65
        while time.monotonic() < deadline:
            stamp, (width, height) = viewport[-1]
            if stamp >= after and 0 < min(width, height) and (width > height) == landscape:
                state = samples[-1][1]
                secure = app.secure_window()
                require(secure == opts.privada, "La ventana cambió de protección al girar")
                require(state[1:] == [False, True, 0, "showing", 1, "disabled"], "La pista dejó de estar activa")
                return dict(width=width, height=height, secure=secure, elapsed=round(stamp - start, 3))
            time.sleep(.08)
        raise RuntimeError("No se pudo comprobar la orientación de la página a tiempo")

    concurrent = playing(app) if opts.otra_app else nullcontext()
    with ThreadingHTTPServer(("127.0.0.1", 0), Server) as server, concurrent as external:
        port = int(app.adb("reverse", "tcp:0", "tcp:" + str(server.server_port)))
        origin = f"http://127.0.0.1:{port}"
        app.url = origin + "/muestra-" + key
        Thread(target=server.serve_forever, daemon=True).start()
        clock = None
        reader = None
        try:
            app.adb("shell", "am", "force-stop", app.package)
            if opts.privada:
                app.open_private()
            else:
                app.adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW",
                        "-d", app.url, "-n", app.component)
            time.sleep(1)
            for _ in range(4):
                page_nodes = app.nodes()
                if samples and any(n.get('content-desc') in ('Editar dirección, ' + app.url,
                                   'Editar dirección, privada, ' + app.url) for n in page_nodes):
                    break
                time.sleep(.5)
            else:
                raise RuntimeError("No llegó el estado de la página local de vídeo")
            menu = point(page_nodes, "Menú")
            # Some WebViews expose only the container in the accessibility tree.
            # Use the fixture's own bounds, constrained to its visible web area.
            web = next(n for n in page_nodes if n.get('class') == 'android.webkit.WebView')
            x, y, right, bottom = app.bounds(web)
            dx, dy = coordinates[-1]
            require(0 < dx < right - x and 0 < dy < bottom - y, "Botón de prueba fuera de pantalla")
            play = (str(x + dx), str(y + dy))
            require(app.secure_window() == opts.privada, "Ventana incorrecta")
            reader = Continuity() if external else prepare(app.serial)
            require(reader is not None, "Se necesita el lector PCM del emulador")
            if not external:
                clock = app.start_clock()
            time.sleep(.6)
            tap(play)
            time.sleep(.9)
            require(samples and samples[-1][1][0] > .3, "El vídeo debe avanzar")
            tap(menu)
            app.choose("Subtítulos del vídeo")
            choices = app.nodes()
            pick = point(choices, "Español")
            point(choices, "Inglés")
            picture("pistas")
            before = samples[-1][1]
            require(not requests and before[1:] == [False, True, 0, "disabled", 0, "disabled"],
                    "Se descargó texto antes de elegir o se detuvo el vídeo")
            start = time.monotonic()
            reader.start(duration)
            time.sleep(.8)
            tap_time = time.monotonic() - start
            tap(pick)
            while time.monotonic() - start < 5:
                if samples and samples[-1][1][4:6] == ["showing", 1]:
                    break
                time.sleep(.1)
            visible = time.monotonic() - start
            require(visible < 5, "La pista elegida no se mostró a tiempo")
            time.sleep(.85)
            picture("subtitulos")
            if opts.giro:
                turns = [observe(False, start + visible)]
                with giro(app.adb):
                    turns.append(observe(True, time.monotonic()))
                    time.sleep(.6)
                    picture("horizontal")
                turns.append(observe(False, time.monotonic()))
                require(turns[-1]["elapsed"] < 7, "El giro terminó fuera de la medición")
            time.sleep(max(0, start + duration + .15 - time.monotonic()))
            events = {"choose": round(tap_time, 3), "visible": round(visible, 3)}
            audio = reader.report(events) if external else reader.report([730], events)
            ticks = [row for stamp, row in list(samples) if start + visible <= stamp <= start + duration]
            require(len(ticks) >= 8 and all(row[1:] == [False, True, 0, "showing", 1, "disabled"]
                                           for row in ticks), "El texto o el estado del vídeo cambió")
            progress = sum(max(0, b[0] - a[0]) for a, b in zip(ticks, ticks[1:]))
            require(progress > 3 and requests == {"/es.vtt": 1}, "Carga inesperada de pistas")
            if clock:
                require("OK (1 test)" in clock.communicate(timeout=35)[0], "Fallo del reloj de medición")
            info = dict(package=app.package, sha256=digest, private=opts.privada,
                        android=int(app.adb("shell", "getprop", "ro.build.version.release")),
                        before=before, after=ticks[-1], observations=len(ticks),
                        advance_seconds=round(progress, 3), track_requests=dict(requests))
            if external:
                info.update(external(), audio=audio)
            else:
                info["pcm"] = audio
            if opts.giro:
                info["rotation"] = turns
            opts.salida.write_text(json.dumps(info, indent=2) + "\n")
            if external:
                require(not audio["sparse"] and info["volume_before"] == info["volume_after"]
                        and not any(s.startswith("cambio=") for s in info["focus"])
                        and audio["median_dbfs"] > -60, "Se perdió la referencia externa o el foco")
                print("Pista activa con otra aplicación", info["advance_seconds"],
                      "s de avance · caídas RMS de 10 ms", audio["rms_10ms_drops"])
            else:
                require(not audio["sparse"] and audio["peak_dbfs"] < -65 and audio["signal_dbfs"]["730"] < -75,
                        "Medición insuficiente o tono detectado")
                print("Pista en pantalla", len(ticks), "lecturas", info["advance_seconds"],
                      "s de avance", audio["nonzero_samples"], "muestras distintas de cero")
        finally:
            if reader and reader.worker.poll() is None:
                reader.worker.terminate()
                reader.worker.wait(timeout=5)
            if clock and clock.poll() is None:
                clock.communicate(timeout=35)
            app.adb("shell", "am", "force-stop", app.package)
            server.shutdown()
            app.adb("reverse", "--remove", f"tcp:{port}")


if __name__ == "__main__":
    main()
