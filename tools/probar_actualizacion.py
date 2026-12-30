#!/usr/bin/env python3
"""Actualización sin desinstalar en un emulador vacío. Usa dos APK con una misma firma de ensayo."""
import argparse
import hashlib
import json
from pathlib import Path
import time

import medir_firmada as ui
from verificar_apk import CODE, VERSION, certificate, require, run

BASE = "http://127.0.0.1:18767"
SITE = "Protección del sitio. Solo rastreadores"
PACKAGE = ui.package


def installed(apk):
    path = ui.adb("shell", "pm", "path", PACKAGE).splitlines()[0].split(":", 1)[1]
    result = ui.adb("shell", "sha256sum", path).split()[0]
    require(result == hashlib.sha256(apk.read_bytes()).hexdigest(), "El instalador no coincide")
    return result


def wait_for(*expected):
    for _ in range(6):
        labels = {node.get(key) for node in ui.nodes() for key in ("text", "content-desc")}
        missing = set(expected) - labels
        if not missing:
            return
        time.sleep(.4)
    raise RuntimeError("No se pudo confirmar " + ", ".join(sorted(missing)))


def visit(route):
    ui.adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW",
           "-d", BASE + route, "-n", ui.component)
    wait_for("Editar dirección, " + BASE + route, "Recargar")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("anterior", type=Path)
    parser.add_argument("nueva", type=Path)
    parser.add_argument("--salida", type=Path, required=True)
    args = parser.parse_args()
    require(PACKAGE in ("app.bruma.browser", "app.bruma.browser.prueba") and ui.adb("shell", "getprop", "ro.hardware") == "ranchu",
            "Usar un emulador desechable con un paquete conocido")
    require("package:" + PACKAGE not in ui.adb("shell", "pm", "list", "packages", PACKAGE).splitlines(),
            "Inicia un emulador sin Bruma. Se preservan las instalaciones existentes.")
    require(certificate(args.anterior) == certificate(args.nueva), "Firmas distintas")
    for apk, code, version in [(args.anterior, 8, "1.4.0"), (args.nueva, CODE, VERSION)]:
        label = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'"
        require(label in run("aapt", "dump", "badging", apk), "Versión inesperada")
    ui.adb("reverse", "tcp:18767", "tcp:18767")
    result = {"android": int(ui.adb("shell", "getprop", "ro.build.version.release")),
              "package": PACKAGE, "certificate_sha256": certificate(args.nueva),
              "earlier": "1.4.0", "version": VERSION}
    print("Instalando y preparando la versión anterior", flush=True)
    require("Success" in ui.adb("install", str(args.anterior.resolve())), "No se instaló 1.4.0")
    result["earlier_sha256"] = installed(args.anterior)
    visit("/estable")
    ui.choose("Menú")
    ui.choose("Guardar en favoritos")
    ui.choose("Guardar")
    wait_for("Protección del sitio")
    ui.choose("Protección del sitio")
    ui.choose("Bloquear anuncios, activado")
    wait_for(SITE, "Recargar")
    visit("/cine")
    expected = ("Editar dirección, " + BASE + "/cine", SITE, "Recargar")
    wait_for(*expected, "Pestañas, 2")
    ui.adb("shell", "input", "keyevent", "HOME")
    time.sleep(1)
    print("Actualizando sin borrar datos", flush=True)
    require("Success" in ui.adb("install", "-r", str(args.nueva.resolve())), "Falló la actualización")
    result["sha256"] = installed(args.nueva)
    ui.adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN", "-c",
           "android.intent.category.LAUNCHER", "-n", ui.component)
    wait_for(*expected, "Pestañas, 2")
    result.update(tabs=2, active="/cine")
    print("Sesión recuperada. Comprobando filtros, silencio y favorito", flush=True)
    ui.choose(SITE)
    wait_for("Bloquear anuncios, desactivado", "Bloquear rastreadores, activado")
    result.update(ads=False, trackers=True)
    ui.choose("Cerrar")
    ui.choose("Menú")
    ui.choose("Silencio permanente")
    wait_for("Página en silencio", "1 de 1", "Silencio nativo", "Protección de página")
    result["confirmed"] = True
    ui.choose("Cerrar")
    ui.choose("Menú")
    ui.choose("Favoritos")
    wait_for("Laboratorio de vídeo")
    ui.choose("Laboratorio de vídeo")
    wait_for("Editar dirección, " + BASE + "/estable", "Recargar")
    result["bookmark"] = "/estable"
    args.salida.parent.mkdir(parents=True, exist_ok=True)
    args.salida.write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n")
    print("Actualización local verificada")


if __name__ == "__main__":
    main()
