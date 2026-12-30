#!/usr/bin/env python3
"""Reabre diez veces un texto largo en la misma página de un AVD limpio de Bruma."""
import argparse
from contextlib import contextmanager
from hashlib import sha256
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
import secrets
from threading import Thread
import time
from urllib.parse import urlsplit

from verificar_apk import require

PARAGRAPHS = 450
TARGET = 221
CYCLES = 10
LONG_RUN = 60


def document():
    start = ('<!doctype html><html lang="es"><meta charset="utf-8">'
             '<meta name="viewport" content="width=device-width,initial-scale=1">'
             '<title>Una travesía larga</title><article><h1>Una travesía larga</h1>')
    parts = [start]
    for i in range(1, PARAGRAPHS+1):
        if i in (1, TARGET, 431):
            title = {1:'El embarcadero', TARGET:'El canal central', 431:'La llegada'}[i]
            parts.append(f'<h2>{title}</h2>')
        parts.append(f'<p>Pasaje {i}. A primera hora cruzamos el lago con el viento a favor. '
                     'Las huellas de la barca desaparecieron al llegar a la otra orilla.</p>')
    return (''.join(parts)+'</article></html>').encode()


@contextmanager
def serve(app):
    body = document()
    route = '/ciclos-'+secrets.token_hex(6)
    loads = []

    class Server(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def do_GET(self):
            if urlsplit(self.path).path != route:
                self.send_error(404)
                return
            loads.append(time.monotonic())
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Security-Policy", "default-src 'none'")
            self.end_headers()
            self.wfile.write(body)

    with ThreadingHTTPServer(('127.0.0.1', 0), Server) as server:
        port = int(app.adb('reverse', 'tcp:0', 'tcp:'+str(server.server_port)))
        app.url = f'http://127.0.0.1:{port}{route}'
        Thread(target=server.serve_forever, daemon=True).start()
        try:
            yield loads
        finally:
            app.adb('shell', 'am', 'force-stop', app.package)
            server.shutdown()
            app.adb('reverse', '--remove', f'tcp:{port}')


def memory(app, detailed=False):
    dump = app.adb('shell', 'dumpsys', 'meminfo', app.package)
    values = {}
    for key, label in [('webviews','WebViews'), ('activities','Activities'), ('pss_kib','TOTAL PSS')]:
        match = re.search(r'\b'+label+r':\s*(\d+)', dump)
        require(match, 'No se informó de '+label)
        values[key] = int(match[1])
    if detailed:
        for key, label in [('views','Views'),('java_kib','Java Heap'),('native_kib','Native Heap')]:
            match = re.search(r'\b'+label+r':\s*(\d+)',dump)
            require(match, 'Falta el desglose de '+label)
            values[key] = int(match[1])
    return values


def run(app, private, loads, extended):
    from probar_lectura_apk import point, tap
    app.adb('shell', 'am', 'force-stop', app.package)
    if private:
        app.open_private()
    else:
        app.adb('shell','am','start','-W','-a','android.intent.action.VIEW','-d',app.url,'-n',app.component)
    time.sleep(1.5)
    page = app.nodes(compressed=True)
    require(len(loads)==1 and app.secure_window()==private, 'Falta la página de ensayo')
    menu = point(page,'Menú')
    initial = memory(app,extended)
    records = []
    for i in range(LONG_RUN if extended else CYCLES):
        tap(menu)
        if i == 0:
            reading = point(app.nodes(compressed=True), 'Modo de lectura')
        tap(reading)
        panel = app.nodes(compressed=True)
        point(panel, 'Volver a la página')
        if i == 0:
            tap(point(panel, 'Índice y enlaces'))
            tap(point(app.nodes(compressed=True), 'El canal central'))
            panel = app.nodes(compressed=True)
        paragraphs = [int(match[1]) for row in panel if
                      (match:=re.match(r'Pasaje (\d+)\.',row.get('text','')))]
        require(TARGET in paragraphs and 1 not in paragraphs, 'Posición de lectura perdida')
        require(not any(row.get('class')=='android.webkit.WebView' for row in panel),
                'La página detrás del artículo intercepta la accesibilidad')
        entry = dict(cycle=i+1, visible=paragraphs, secure=app.secure_window(), reading=memory(app,extended))
        tap(point(panel, 'Volver a la página'))
        entry['page'] = memory(app,extended)
        require(entry['secure']==private==app.secure_window(), 'Cambió la protección de captura')
        require(len(loads)==1, 'El lector recargó el documento')
        print('Apertura', i+1, '· párrafos', paragraphs, '· vistas', entry['reading']['webviews'],
              '· PSS al volver',entry['page']['pss_kib'], 'KiB', flush=True)
        records.append(entry)
    page = app.nodes(compressed=True)
    point(page, 'Menú')
    require(any(n.get('class')=='android.webkit.WebView' for n in page) and len(loads)==1,
            'No se volvió a la misma página')
    result = dict(initial=initial, cycles=records, document_loads=len(loads), page_restored=True)
    if extended:
        time.sleep(15)
        result['idle_after_15s'] = memory(app,True)
        require(app.secure_window()==private and len(loads)==1,'Cambio inesperado durante el reposo')
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--salida', type=Path, required=True)
    parser.add_argument('--privada',action='store_true')
    parser.add_argument('--prolongada',action='store_true',
                        help='Mide 60 aperturas, separa los tipos de memoria y vuelve a medir tras 15 s en reposo')
    opts = parser.parse_args()
    import medir_firmada as app
    system = int(app.adb('shell','getprop','ro.build.version.release'))
    require(app.package=='app.bruma.browser.prueba' and
            app.adb('shell','getprop','ro.hardware')=='ranchu' and
            app.adb('emu','avd','name').splitlines()[0]=={15:'BrumaClasico',16:'Bruma16K',17:'BrumaNuevo'}.get(system),
            'Solo para un emulador desechable de Bruma con la edición de prueba')
    require(not opts.salida.exists(), 'Elige una salida nueva')
    app.check_release(app.adb('shell','dumpsys','package',app.package))
    apk = app.adb('shell','pm','path',app.package).splitlines()[0].split(':',1)[1]
    digest = app.adb('shell','sha256sum',apk).split()[0]
    with serve(app) as loads:
        record = run(app,opts.privada,loads,opts.prolongada)
    record.update(android=system,private=opts.privada,package=app.package,sha256=digest,
                  paragraphs=PARAGRAPHS,document_sha256=sha256(document()).hexdigest(),target=TARGET)
    opts.salida.parent.mkdir(parents=True,exist_ok=True)
    with opts.salida.open('x',encoding='utf-8') as output:
        output.write(json.dumps(record,indent=2)+'\n')
    measurements = [record['initial']]+[r[k] for r in record['cycles'] for k in ('reading','page')]
    if opts.prolongada:
        measurements.append(record['idle_after_15s'])
    require(all(x['webviews']==x['activities']==1 and x['pss_kib']>0 for x in measurements),
            'No se conservó una sola vista web y una actividad')


if __name__=='__main__':
    main()
