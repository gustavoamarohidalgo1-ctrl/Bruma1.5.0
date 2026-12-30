"""Actúa solo sobre el AVD efímero de Bruma y devuelve su rotación original al terminar."""
from contextlib import contextmanager
import re
import time


@contextmanager
def giro(adb, *, display=False):
    avd = adb("emu", "avd", "name").splitlines()[0]
    legacy = avd == "BrumaAntiguo" and adb("shell", "getprop", "ro.build.version.sdk") == "30"
    if (not legacy and avd not in ("BrumaNuevo", "BrumaClasico", "Bruma16K")) or adb("shell", "getprop", "ro.hardware") != "ranchu":
        raise RuntimeError("El giro requiere un emulador de Bruma")
    # Android 11 uses a different wm command. Its settings can be read back,
    # but its launcher policy has no 'default' reset, so leave that alone.
    setting = ("shell", "wm", "set-user-rotation" if legacy else "user-rotation")
    display = display and not legacy

    def mode_now():
        if not legacy:
            return adb(*setting)
        auto = adb("shell", "settings", "get", "system", "accelerometer_rotation")
        if auto == "1":
            return "free"
        if auto == "0":
            return "lock " + adb("shell", "settings", "get", "system", "user_rotation")
        return ""

    previous = mode_now()
    angle = adb("shell", "settings", "get", "system", "user_rotation")
    if not re.fullmatch(r"free|lock [0-3]", previous) or angle not in ("0", "1", "2", "3"):
        raise RuntimeError("No se pudo comprobar la orientación inicial")
    # A portrait-only launcher can override the user rotation between test runs.
    fixed = ("shell", "wm", "fixed-to-user-rotation")
    original = adb(*fixed) if display else None
    if display and original not in ("default", "enabled", "disabled", "enabled_if_no_auto_rotation"):
        raise RuntimeError("No se pudo comprobar la política de giro del AVD")

    def confirmed(mode):
        # SettingsProvider may commit the request after the shell returns.
        deadline = time.monotonic() + 1.4
        while time.monotonic() < deadline:
            if mode_now() == mode:
                if not legacy:
                    return True
                # Restoring the display density can trigger a second settings
                # update. Let that finish before accepting the reported mode.
                time.sleep(.25)
                if mode_now() == mode:
                    return True
            time.sleep(.06)
        return False

    def landscape():
        adb(*setting, "lock", "1")
        if not confirmed("lock 1"):
            raise RuntimeError("El sistema no aplicó el giro solicitado")

    try:
        if display:
            adb(*fixed, "enabled")
        landscape()
        yield landscape
    finally:
        try:
            adb(*setting, "lock", angle)
            if previous == "free":
                adb(*setting, "free")
            if not confirmed(previous):
                raise RuntimeError("No se recuperó la orientación inicial")
        finally:
            if display:
                adb(*fixed, original)
                if adb(*fixed) != original:
                    raise RuntimeError("No se recuperó la política de giro inicial")

