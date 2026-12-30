package app.bruma.browser

import android.content.Context
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * The only factory for browser surfaces. No navigation, restored state or popup transport
 * may be delivered to an unverified WebView. Does not change Android's global audio settings.
 */
object Silence {
    val supported: Boolean get() = runCatching {
        WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
    }.getOrDefault(false)
    val profiles: Boolean get() = runCatching {
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    }.getOrDefault(false)

    private var documentScript: String? = null

    // Called only from the WebView thread. Ship the second guard locally so even
    // a cold launch, an offline page or a private tab has the same protection.
    private fun script(context: Context): String =
        documentScript ?: context.assets.open("silence.js").bufferedReader(Charsets.UTF_8).use {
            it.readText().also { text -> check(text.isNotBlank()); documentScript = text }
        }

    fun create(context: Context, privateProfile: String?): WebView? {
        if (!supported || (privateProfile != null && !profiles)) return null
        var instance: WebView? = null
        return try {
            val guard = script(context)
            val view = WebView(context)
            instance = view
            // setProfile must precede all other operations. The new profile starts empty.
            if (privateProfile != null) {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    WebViewCompat.setProfile(view, privateProfile)
                } else { view.destroy(); return null }
            }
            check(enforce(view))
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(view, guard, setOf("*"))
            } else { view.destroy(); return null }
            view
        } catch (_: Exception) {
            instance?.destroy()
            null
        } catch (_: LinkageError) {
            instance?.destroy()
            null
        }
    }

    private fun correctSettings(view: WebView) = !view.isSoundEffectsEnabled &&
        !view.isHapticFeedbackEnabled && view.settings.mediaPlaybackRequiresUserGesture

    private fun enforce(view: WebView): Boolean = runCatching {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) return false
        WebViewCompat.setAudioMuted(view, true)
        view.isSoundEffectsEnabled = false
        view.isHapticFeedbackEnabled = false
        if (!view.settings.mediaPlaybackRequiresUserGesture) view.settings.mediaPlaybackRequiresUserGesture = true
        WebViewCompat.isAudioMuted(view) && correctSettings(view)
    }.getOrDefault(false)

    enum class Check { MUTED, RESTORED, FAILED }

    /** Observe first so a lost flag isn't hidden by an unconditional write.
     * No operation setting the flag to false exists in the application. */
    fun audit(view: WebView): Check = runCatching {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) return Check.FAILED
        val before = WebViewCompat.isAudioMuted(view) && correctSettings(view)
        if (!enforce(view)) Check.FAILED else if (before) Check.MUTED else Check.RESTORED
    }.getOrDefault(Check.FAILED)

    // Installation is checked separately from the native mute. A web page can
    // never disable native protection by returning a value to this check.
    internal fun checkDocument(view: WebView, result: (Boolean) -> Unit) {
        runCatching {
            view.evaluateJavascript("window[Symbol.for('bruma.silence.3')]===true") {
                result(it == "true")
            }
        }.onFailure { result(false) }
    }
}
