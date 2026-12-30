"""El giro es local al AVD y se restaura también al fallar una medición."""
import unittest

from giro_avd import giro


class RotationChecks(unittest.TestCase):
    def setUp(self):
        self.device = "Bruma16K"
        self.mode = "free"
        self.angle = "0"
        self.changes = []
        self.fixed = "default"

    def adb(self, *args):
        if args == ("emu", "avd", "name"):
            return self.device + "\nOK"
        if args == ("shell", "getprop", "ro.hardware"):
            return "ranchu"
        if args == ("shell", "settings", "get", "system", "user_rotation"):
            return self.angle
        if args[:3] == ("shell", "wm", "fixed-to-user-rotation"):
            if len(args) == 4:
                self.fixed = args[3]
                return ""
            return self.fixed
        self.assertEqual(("shell", "wm", "user-rotation"), args[:3])
        if len(args) == 3:
            return self.mode
        self.mode = " ".join(args[3:])
        self.changes.append(self.mode)
        if args[3] == "lock":
            self.angle = args[4]
        return ""

    def test_android_11_restores_lock_and_leaves_launcher_policy_alone(self):
        self.device = "BrumaAntiguo"
        self.mode = "lock 0"

        def legacy(*args):
            if args == ("shell", "getprop", "ro.build.version.sdk"):
                return "30"
            if args == ("shell", "settings", "get", "system", "accelerometer_rotation"):
                return "1" if self.mode=="free" else "0"
            if args[:2] == ("shell","wm"):
                self.assertEqual(args[2], "set-user-rotation")
                self.assertGreater(len(args),3)
                return self.adb("shell","wm","user-rotation",*args[3:])
            return self.adb(*args)

        with giro(legacy,display=True):
            self.assertEqual(("lock 1","1"),(self.mode,self.angle))
        self.assertEqual(("lock 0","0","default"),(self.mode,self.angle,self.fixed))

    def test_failed_capture_restores_auto_rotation(self):
        with self.assertRaisesRegex(RuntimeError, "interrumpida"):
            with giro(self.adb):
                self.assertEqual("lock 1", self.mode)
                raise RuntimeError("captura interrumpida")
        self.assertEqual(("free", "0"), (self.mode, self.angle))

    def test_locked_orientation_is_preserved(self):
        self.mode, self.angle = "lock 2", "2"
        with giro(self.adb):
            self.assertEqual("lock 1", self.mode)
        self.assertEqual(("lock 2", "2"), (self.mode, self.angle))

    def test_reapply_after_resizing_then_restore_the_original(self):
        with giro(self.adb) as lock:
            self.mode = "free"
            self.angle = "0"
            lock()
            self.assertEqual(("lock 1", "1"), (self.mode, self.angle))
        self.assertEqual(("free", "0"), (self.mode, self.angle))

    def test_layout_failure_restores_display_policy(self):
        self.fixed = "disabled"
        with self.assertRaisesRegex(RuntimeError, "cancelada"):
            with giro(self.adb, display=True):
                self.assertEqual("enabled", self.fixed)
                raise RuntimeError("cancelada")
        self.assertEqual(("free", "0", "disabled"), (self.mode, self.angle, self.fixed))

    def test_rejects_unrelated_avd_before_any_change(self):
        self.device = "Otro"
        with self.assertRaisesRegex(RuntimeError, "emulador de Bruma"):
            with giro(self.adb):
                self.fail("No se debe modificar este AVD")
        self.assertEqual([], self.changes)


if __name__ == "__main__":
    unittest.main()

