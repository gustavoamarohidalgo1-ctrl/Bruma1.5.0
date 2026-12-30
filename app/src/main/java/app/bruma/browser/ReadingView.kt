package app.bruma.browser

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.BulletSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.QuoteSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.doOnNextLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

internal class ReadingColors(paper: Boolean, secret: Boolean) {
    val page = if (paper) color("F8F4EA") else ink
    val text = if (paper) color("242C31") else color("E4EEF3")
    val secondary = if (paper) color("515E62") else sub
    val line = if (paper) color("D7D2C6") else edge
    val highlight = when {
        paper && secret -> color("65399B")
        secret -> purple
        paper -> color("00655C")
        else -> accent
    }
}

/** A bounded window of native text rows. Do not keep the DOM, HTML, bitmaps,
 * a second WebView or a saved-state copy of the extracted text. */
internal class ReadingView(
    private val browser: BrowserActivity, private val article: Article,
    source: String, private val secret: Boolean, initial: ReadingStyle,
    private val follow: (String) -> Unit
) : RecyclerView.Adapter<ReadingView.Holder>() {
    private val layout = LinearLayoutManager(browser)
    private val locale = Locale.forLanguageTag(article.language)
    private val byline = listOf(source,
        locale.getDisplayName(Locale.forLanguageTag("es")).replaceFirstChar { it.titlecase() })
        .filter { it.isNotBlank() }.joinToString("  ·  ")
    var style = initial
        private set
    var colors = ReadingColors(style.paper,secret)
        private set
    private var generation = 0
    private var selected: Article.Match? = null
    val list = RecyclerView(browser).apply {
        layoutManager = layout
        itemAnimator = null
        adapter = this@ReadingView
        isSaveEnabled = false
        isSoundEffectsEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        isVerticalScrollBarEnabled = true
    }

    class Holder(val view: TextView) : RecyclerView.ViewHolder(view)
    override fun getItemCount() = article.rows.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(TextView(browser).apply {
        layoutParams = RecyclerView.LayoutParams(MATCH,WRAP)
        isSaveEnabled = false
        isSoundEffectsEnabled = false
        isHapticFeedbackEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        setTextIsSelectable(false)
    })

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val hit = selected
        bind(holder.view,article.rows[position],if (hit?.row==position) hit else null,position==itemCount-1)
    }

    private fun bind(target: TextView, row: Passage, hit: Article.Match?, last: Boolean) {
        val source = row.type=="source"
        val header = row.type=="title"
        val heading = row.heading || header
        val code = row.type=="pre"
        val sans = source || heading || !style.serif
        val foreground = when {
            source -> colors.highlight
            row.type=="quote" -> colors.secondary
            else -> colors.text
        }
        val size = when {
            source -> 13
            header -> style.size+11
            row.type=="sub" -> style.size+1
            row.heading -> style.size+4
            code -> style.size-2
            else -> style.size
        }
        val top = when {
            source -> 24
            header -> 10
            row.heading -> 20
            else -> 7
        }
        val bottom = if (last) 64 else if (header) 16 else 7
        val span = SpannableString(if (source) byline else if (header && row.text.isEmpty()) "Artículo" else row.text)
        val flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        if (row.type=="quote") span.setSpan(QuoteSpan(colors.highlight),0,span.length,flags)
        if (row.type=="li") span.setSpan(BulletSpan(10.dp,colors.highlight),0,span.length,flags)
        row.links.forEach { link ->
            span.setSpan(object : ClickableSpan() {
                override fun updateDrawState(ds: TextPaint) {
                    ds.color = colors.highlight
                    ds.isUnderlineText = true
                }
                override fun onClick(widget: View) { follow(link.destination) }
            },link.start,link.end,flags)
        }
        if (hit!=null) {
            span.setSpan(BackgroundColorSpan(color("FFDC90")),hit.start,hit.end,flags)
            span.setSpan(ForegroundColorSpan(ink),hit.start,hit.end,flags)
        }
        target.apply {
            ViewCompat.setAccessibilityHeading(this,heading)
            textLocale = if (source || article.language.isEmpty()) Locale.getDefault() else locale
            typeface = when {
                code -> Typeface.MONOSPACE
                !sans -> Typeface.SERIF
                heading -> context.manrope(760)
                source -> context.manrope(660)
                else -> context.manrope(510)
            }
            letterSpacing = if (header) -.03f else 0f
            textSize = size.toFloat()
            includeFontPadding = true
            setLineSpacing(0f,if (heading || source) 1.07f else 1.32f)
            gravity = Gravity.TOP or Gravity.START
            setTextColor(foreground)
            setLinkTextColor(colors.highlight)
            movementMethod = if (row.links.isEmpty()) null else LinkMovementMethod.getInstance()
            isClickable = false
            isLongClickable = false
            isFocusable = row.links.isNotEmpty()
            pad(0,top,0,bottom)
            text = span
        }
    }

    fun spot(): ReadingSpot? {
        val row = layout.findFirstVisibleItemPosition()
        val child = layout.findViewByPosition(row) as? TextView ?: return null
        val lines = child.layout ?: return null
        if (row !in article.rows.indices || lines.lineCount==0) return null
        val top = child.top+child.totalPaddingTop
        val line = lines.getLineForVertical(maxOf(0,-top))
        return ReadingSpot(row,lines.getLineStart(line),top+lines.getLineTop(line))
    }

    fun position(anchor: ReadingSpot, keepOffset: Boolean = false) {
        if (anchor.row !in article.rows.indices) return
        val call = ++generation
        list.stopScroll()
        layout.scrollToPositionWithOffset(anchor.row,0)
        list.doOnNextLayout {
            list.post {
                if (call!=generation || !list.isAttachedToWindow) return@post
                val child = layout.findViewByPosition(anchor.row) as? TextView ?: return@post
                val lines = child.layout ?: return@post
                val line = lines.getLineForOffset(anchor.character.coerceIn(0,child.length()))
                val offset = if (keepOffset) anchor.offset else 12.dp
                val shift = child.top+child.totalPaddingTop+lines.getLineTop(line)-offset
                if (keepOffset || anchor.character!=0) list.scrollBy(0,shift)
            }
        }
    }
    fun appearance(value: ReadingStyle) {
        val anchor = spot()
        style = value
        colors = ReadingColors(style.paper,secret)
        notifyItemRangeChanged(0,itemCount)
        if (anchor!=null) position(anchor,true)
    }
    fun select(hit: Article.Match?) {
        val old = selected
        selected = hit
        if (old!=null && old.row!=hit?.row) notifyItemChanged(old.row)
        if (hit!=null) {
            notifyItemChanged(hit.row)
            position(ReadingSpot(hit.row,hit.start))
        }
    }
    fun detach() {
        generation++
        list.adapter = null
    }
}
