#!/usr/bin/env python3
"""Comprueba el retorno a la navegación tras actualizar WebView en el AVD Android 11."""
import argparse
from contextlib import contextmanager
from hashlib import sha256
from http.server import ThreadingHTTPServer
import json
from pathlib import Path
import re
from threading import Thread
import time

import servir_ejemplo as example
from verificar_apk import require


def state(app):
    adb = app.adb
    require(adb('shell','getprop','ro.hardware') == 'ranchu' and
            adb('emu','avd','name').splitlines()[0] == 'BrumaAntiguo' and
            adb('shell','getprop','ro.build.version.sdk') == '30' and
            app.package == 'app.bruma.browser.prueba', 'Se requiere BrumaAntiguo con la edición de prueba')
    manifest = adb('shell','dumpsys','package',app.package)
    app.check_release(manifest)
    path = adb('shell','pm','path',app.package).splitlines()[0].split(':',1)[1]
    provider = next(line.strip() for line in adb('shell','dumpsys','webviewupdate').splitlines()
                    if 'Current WebView package' in line)
    stamps = re.findall(r'\b(?:firstInstallTime|lastUpdateTime)=[^\n]+',manifest)
    require(len(stamps) == 2, 'No se puede comprobar la continuidad de la instalación')
    return dict(android=11, package=app.package, sha256=adb('shell','sha256sum',path).split()[0],
                provider=provider, install_stamps_sha256=sha256('\n'.join(sorted(stamps)).encode()).hexdigest())


@contextmanager
def article(app):
    adb = app.adb
    # Use the same local story and resources as the illustrated guide.
    loads = []
    class Counter(example.Example):
        def do_GET(self):
            if self.path == '/lectura' and self.command == 'GET':
                loads.append(1)
            super().do_GET()
    prior = example.PORT
    with ThreadingHTTPServer(('127.0.0.1',0),Counter) as server:
        Thread(target=server.serve_forever,daemon=True).start()
        port = int(adb('reverse','tcp:0',f'tcp:{server.server_port}'))
        example.PORT = port
        app.url = f'http://127.0.0.1:{port}/lectura'
        try:
            yield loads
        finally:
            adb('reverse','--remove',f'tcp:{port}')
            server.shutdown()
            example.PORT = prior


def labels(app):
    return [n.get('text') or n.get('content-desc') for n in app.nodes(compressed=True)]


def run(app, private, loads):
    adb = app.adb
    start = len(loads)
    if private:
        app.open_private()
    else:
        adb('shell','am','start','-W','-a','android.intent.action.VIEW','-d',app.url,'-n',app.component)
    time.sleep(1.2)
    require(len(loads)==start+1, 'No se abrió el documento')
    app.choose('Menú')
    app.choose('Modo de lectura')
    reader = labels(app)
    title = 'La otra orilla'
    mode = 'Privada' if private else 'Lectura'
    require(mode in reader and title in reader and 'Volver a la página' in reader
            and app.secure_window() == private, 'Lector o perfil incorrecto')
    app.choose('Buscar en el artículo')
    adb('shell','input','text','vela')
    time.sleep(.6)
    require('1 de 2' in labels(app), 'La búsqueda no encontró el texto del artículo')
    app.choose('Coincidencia siguiente')
    require('2 de 2' in labels(app), 'No se alcanzó la segunda coincidencia')
    app.choose('Cerrar búsqueda')
    app.choose('Volver a la página')
    app.choose('Menú')
    if 'Silencio permanente' not in labels(app):
        adb('shell','input','swipe','408','1480','408','650','380')
        time.sleep(.6)
    app.choose('Silencio permanente')
    app.choose('Comprobar ahora')
    panel = labels(app)
    native = '2 de 2' if private else '1 de 1'
    require('Página en silencio' in panel and 'Silencio nativo' in panel
            and 'Protección de página' in panel and native in panel
            and panel.count('1 de 1') == (1 if private else 2), 'Falta una capa de silencio')
    require(app.secure_window()==private and len(loads)==start+1,'Cambio de perfil o recarga de página')
    app.choose('Entendido')
    return dict(private=private, document_loads=len(loads)-start, title=title,
                results=['1 de 2','2 de 2'], native=native, page='1 de 1', secure=private)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--antes',required=True,type=Path,help='Informe de rechazo o registro previo al cambio')
    parser.add_argument('--salida',required=True,type=Path)
    parser.add_argument('--preparar',action='store_true',help='Registra el proveedor y la instalación antes de actualizar')
    args = parser.parse_args()
    require(args.antes.is_file() and not args.salida.exists(), 'Se necesita un informe previo y una ruta nueva')
    previous = json.loads(args.antes.read_text())
    import medir_firmada as app
    fresh = state(app)
    require(all(fresh[k]==previous[k] for k in ('android','sha256','package')),'Cambio de APK')
    if args.preparar:
        require(fresh['provider']==previous['provider'] and previous['attempts']==2 and
                previous['navigation_requests']==0 and previous['control_request_status']==200,
                'Falta la prueba de bloqueo')
        app.adb('shell','am','force-stop',app.package)
    else:
        require(previous['install_stamps_sha256']==fresh['install_stamps_sha256'] and
                previous['provider']!=fresh['provider'], 'No se ha actualizado solo WebView')
        fresh['before'] = previous
        with article(app) as loads:
            fresh['normal'] = run(app,False,loads)
            fresh['privada'] = run(app,True,loads)
    args.salida.parent.mkdir(parents=True,exist_ok=True)
    args.salida.write_text(json.dumps(fresh,ensure_ascii=False,indent=2)+'\n')
    print('Proveedor e instalación registrados' if args.preparar else 'Lectura, búsqueda y silencio confirmados tras actualizar WebView')


if __name__=='__main__':
    main()
