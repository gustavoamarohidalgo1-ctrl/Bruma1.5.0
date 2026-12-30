#!/usr/bin/env python3
"""Verifica el rechazo antes de la red en un AVD aislado con WebView antiguo."""
import argparse
import json
from sonda_local import count_requests
from pathlib import Path
import subprocess
import time

import medir_firmada as ui
from verificar_apk import require


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--salida", type=Path, required=True)
    args = parser.parse_args()
    require(ui.adb("shell", "getprop", "ro.hardware") == "ranchu"
            and ui.adb("emu", "avd", "name").splitlines()[0] == "BrumaAntiguo",
            "Solo para el emulador de pruebas BrumaAntiguo")
    ui.check_release(ui.adb("shell", "dumpsys", "package", ui.package))
    apk = ui.adb("shell", "pm", "path", ui.package).splitlines()[0].split(":", 1)[1]
    digest = ui.adb("shell", "sha256sum", apk).split()[0]
    provider = next(line.strip() for line in ui.adb("shell", "dumpsys", "webviewupdate").splitlines()
                    if "Current WebView package" in line)
    title = "Silencio no disponible"
    actions = ["Reintentar", "Ir al inicio"]
    args.salida.parent.mkdir(parents=True, exist_ok=True)
    with count_requests(ui.adb) as (port, hits):
        ui.adb("shell", "am", "force-stop", ui.package)
        ui.adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW", "-d",
               f"http://127.0.0.1:{port}/prueba", "-n", ui.component)
        for attempt in (1, 2):
            time.sleep(1.2)
            for _ in range(4):
                labels = {n.get("text") for n in ui.nodes()}
                if set([title] + actions) <= labels:
                    break
            else:
                raise RuntimeError("Falta el rechazo preventivo")
            if attempt == 1:
                ui.choose("Reintentar")
        require(hits["page"] == 0, "La app accedió al servidor de prueba")
        image = subprocess.check_output(["adb", "-s", ui.serial, "exec-out", "screencap", "-p"])
        require(image.startswith(b"\x89PNG"), "Captura no disponible")
        args.salida.with_suffix(".png").write_bytes(image)
        ui.choose("Ir al inicio")
        require(any("Actualizar WebView" in (n.get("text") or "") for n in ui.nodes()),
                "Falta el estado de inicio")
        require(hits["page"] == 0, "Se produjo una solicitud tardía")
        result = dict(android=int(ui.adb("shell", "getprop", "ro.build.version.release")),
                      sha256=digest, package=ui.package, provider=provider, attempts=2,
                      control_request_status=200, navigation_requests=hits["page"],
                      message=title, actions=actions, home="Actualizar WebView")
        args.salida.write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n")
        print("Dos intentos bloqueados con el control de red verificado")


if __name__ == "__main__":
    main()
