package app.bruma.browser

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/** Never requests audio focus or changes any volume. Output device callbacks are
 * additional checkpoints, not a microphone or evidence of acoustic silence. */
class SilenceMonitor(context: Context, private val verify: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val manager = context.applicationContext.getSystemService(AudioManager::class.java)
    private var registered = false
    private var visible = false
    private var active = false
    private var attempts = 0
    private val retry = Runnable { register() }

    // A transient route service failure must not disable checks for the rest
    // of this session. Bound retries, then try again on a foreground change.
    private fun register() {
        main.removeCallbacks(retry)
        if (!active || registered) return
        registered = runCatching { manager.registerAudioDeviceCallback(callback,main) }.isSuccess
        if (!registered && visible && attempts<3) {
            main.postDelayed(retry,1_000L shl attempts)
            attempts++
        }
    }
    // Some route changes complete after the callback, especially when
    // disconnecting a headset. Check the settled state without waking the CPU.
    private val settled = Runnable { if (active) verify() }

    fun afterTransition() {
        main.removeCallbacks(settled)
        if (active) main.postDelayed(settled,360L)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!visible || !active) return
            verify()
            if (active && visible) main.postDelayed(this,1_000L)
        }
    }
    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(devices: Array<out AudioDeviceInfo>) = route(devices)
        override fun onAudioDevicesRemoved(devices: Array<out AudioDeviceInfo>) = route(devices)
    }
    private fun route(devices: Array<out AudioDeviceInfo>) {
        if (active && devices.any { it.isSink }) {
            verify()
            afterTransition()
        }
    }
    fun setActive(value: Boolean) {
        if (active == value) return
        active = value
        if (!value) main.removeCallbacks(settled)
        attempts = 0
        main.removeCallbacks(retry)
        if (active) register()
        else if (registered) {
            runCatching { manager.unregisterAudioDeviceCallback(callback) }
            registered = false
        }
        reschedule()
    }
    fun setVisible(value: Boolean) {
        visible = value
        if (value) { attempts = 0; register() } else main.removeCallbacks(retry)
        reschedule()
        afterTransition()
    }
    private fun reschedule() {
        main.removeCallbacks(tick)
        if (active && visible) main.postDelayed(tick,1_000L)
    }
    fun close() { setVisible(false); setActive(false) }
}
