#!/usr/bin/env python3
"""Contrasta el arranque del instalador con HTML estático y con medios de prueba sin ningún toque."""
import argparse
import json
from pathlib import Path
import secrets
import time

import medir_firmada as app
from salida_pcm import prepare
from verificar_apk import require


def capture(automatic):
    app.token = str(10**15 + secrets.randbelow(9 * 10**15))
    app.args.al_cargar = automatic
    app.url = (app.base + "/stress-" + app.token + "-inicio" if automatic
               else "http://127.0.0.1:18767/estable")
    app.adb("shell", "am", "force-stop", app.package)
    app.adb("shell", "input", "keyevent", "HOME")
    clock = app.start_clock()
    stream = prepare(app.serial)
    require(stream, "Hace falta el canal PCM virtual")
    start = time.monotonic()
    stream.start(12)
    time.sleep(1.1)
    events = {"load": round(time.monotonic() - start, 3)}
    app.adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW", "-d",
            app.url, "-n", app.component)
    time.sleep(max(0, start + 7.2 - time.monotonic()))
    if automatic:
        details = app.page_report()
    else:
        text = {n.get(field) for n in app.nodes() for field in ("text", "content-desc")}
        require("Editar dirección, " + app.url in text and "Recargar" in text,
                "No se verificó la página estática")
        details = {}
    events["verified"] = round(time.monotonic() - start, 3)
    sample = stream.report([537, 730, 953, 1191], events)
    require("OK (1 test)" in clock.communicate(timeout=30)[0], "Reloj interrumpido")
    return dict(automatic=automatic, pcm=sample, **details)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--salida", type=Path, required=True)
    output = parser.parse_args().salida
    # An incomplete sample never counts as silence. Keep it alongside the
    # retry and only resume the same AVD, APK and sequence.
    require(app.adb("shell", "getprop", "ro.hardware") == "ranchu", "Se necesita un emulador")
    app.check_release(app.adb("shell", "dumpsys", "package", app.package))
    apk = app.adb("shell", "pm", "path", app.package).splitlines()[0].split(":", 1)[1]
    digest = app.adb("shell", "sha256sum", apk).split()[0]
    for port in (18766, 18767):
        app.adb("reverse", f"tcp:{port}", f"tcp:{port}")
    order = [False, True, True, False]
    data = dict(android=int(app.adb("shell", "getprop", "ro.build.version.release")),
                package=app.package, sha256=digest, observations=[], incomplete=[])
    output.parent.mkdir(parents=True, exist_ok=True)
    if output.exists():
        prior = json.loads(output.read_text())
        require(all(prior[k] == data[k] for k in ("android", "package", "sha256")),
                "El registro corresponde a otro instalador o sistema")
        data["incomplete"].extend(prior.get("incomplete", []))
        for row in prior["observations"]:
            key = "incomplete" if row["pcm"]["sparse"] else "observations"
            data[key].append(row)
        require([r["automatic"] for r in data["observations"]] == order[:len(data["observations"])]
                and len(data["observations"]) < len(order), "Usa otra salida para una serie nueva")
    for row in data["incomplete"] + data["observations"]:
        require(row["pcm"]["peak_dbfs"] < -65 and max(row["pcm"]["signal_dbfs"].values()) < -75,
                "La serie previa registró una señal inesperada")
    for automatic in order[len(data["observations"]):]:
        for attempt in range(3):
            row = capture(automatic)
            pcm = row["pcm"]
            data["incomplete" if pcm["sparse"] else "observations"].append(row)
            output.write_text(json.dumps(data, indent=2) + "\n")
            print("Automático" if automatic else "Estático", pcm["peak_int"], pcm["nonzero_samples"],
                  pcm["signal_dbfs"], "incompleto" if pcm["sparse"] else "completo", flush=True)
            require(pcm["peak_dbfs"] < -65 and max(pcm["signal_dbfs"].values()) < -75,
                    "Señal inesperada durante la reproducción")
            if not pcm["sparse"]:
                break
        else:
            raise RuntimeError("Se requiere una medición con suficiente cobertura PCM")


if __name__ == "__main__":
    main()
