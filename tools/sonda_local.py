"""Contador HTTP efímero para comprobar rechazos en el AVD, sin registrar direcciones."""
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread
import subprocess
import time

from verificar_apk import require


def fixture_ready(adb):
    """Comprueba la ruta del AVD que usa el ensayo de ventanas, sin abrir Bruma."""
    require(adb("shell", "getprop", "ro.hardware") == "ranchu", "Se requiere un emulador de ensayo")
    command = ("(printf 'GET /start HTTP/1.0\\r\\nHost: 10.0.2.2:18766\\r\\n\\r\\n'; sleep 0.3) "
               "| toybox nc -w 3 10.0.2.2 18766")
    for attempt in range(1, 7):
        try:
            response = adb("shell", command)
        except subprocess.CalledProcessError:
            response = ""
        if (response.startswith(("HTTP/1.0 200 ", "HTTP/1.1 200 ")) and
                "<title>Pruebas de Bruma</title>" in response and 'id="another"' in response):
            return attempt
        if attempt < 6:
            time.sleep(.5)
    raise RuntimeError("El AVD no recibe /start de tools/sitio_pruebas.py por 10.0.2.2:18766")


@contextmanager
def count_requests(adb, port=0):
    require(adb("shell", "getprop", "ro.hardware") == "ranchu", "Se requiere un emulador de ensayo")
    previous = []
    if port:
        previous = [p.split()[-1] for p in adb("reverse", "--list").splitlines()
                    if len(p.split()) >= 2 and p.split()[-2] == f"tcp:{port}"]
        require(not previous or previous == [f"tcp:{port}"], "El puerto pertenece a otro ensayo")
    hits = {"control": 0, "page": 0}

    class Probe(BaseHTTPRequestHandler):
        def do_GET(self):
            hits["control" if self.path == "/testigo" else "page"] += 1
            self.send_response(200)
            self.send_header("Content-Length", "2")
            self.end_headers()
            self.wfile.write(b"OK")

        do_HEAD = do_GET

        def log_message(self, *_):
            pass

    with ThreadingHTTPServer(("127.0.0.1", 0), Probe) as site:
        Thread(target=site.serve_forever, daemon=True).start()
        assigned = adb("reverse", f"tcp:{port}", f"tcp:{site.server_port}")
        port = port or int(assigned)
        try:
            reply = adb("shell", "(printf 'GET /testigo HTTP/1.0\\r\\nHost: 127.0.0.1\\r\\n\\r\\n'"
                        f" ; sleep 0.4) | toybox nc -w 4 127.0.0.1 {port}")
            require("200 OK" in reply and hits == {"control": 1, "page": 0},
                    "Falta la referencia HTTP desde Android")
            yield port, hits
        finally:
            site.shutdown()
            if previous:
                adb("reverse", f"tcp:{port}", previous[0])
            else:
                adb("reverse", "--remove", f"tcp:{port}")
