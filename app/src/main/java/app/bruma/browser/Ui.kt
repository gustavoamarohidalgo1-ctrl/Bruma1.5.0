package app.bruma.browser

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.core.graphics.PathParser
import androidx.core.graphics.toColorInt
import kotlin.math.roundToInt

internal const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
internal val Context.largeText get() = resources.configuration.run {
    fontScale>=1.45f || (screenWidthDp<360 && fontScale>1.15f)
}
internal val Int.dp get() = (this*Resources.getSystem().displayMetrics.density).roundToInt()
internal fun color(s: String) = "#$s".toColorInt()
internal val ink = color("091420")
internal val layer = color("112231")
internal val panel = color("152838")
internal val edge = color("243848")
internal val snow = color("F4F9FC")
internal val sub = color("A7BCCB")
internal val accent = color("85EFDB")
internal val purple = color("C3ADFF")
internal val coral = color("FFAB9F")
internal val inactive = color("657D91")
internal val darkText = color("102D34")

internal fun shape(bg: Int, radius: Int, stroke: Int = 0) = GradientDrawable().apply {
    setColor(bg)
    cornerRadius = radius.dp.toFloat()
    if (stroke != 0) setStroke(maxOf(1,1.dp),stroke)
}
internal fun View.press(label: String? = null, action: () -> Unit): View {
    if (label != null) contentDescription = label
    isSoundEffectsEnabled = false
    isHapticFeedbackEnabled = false
    isFocusable = true
    if (foreground == null) {
        foreground = RippleDrawable(ColorStateList.valueOf(0x257BDACC),null,shape(Color.WHITE,18))
    }
    setOnClickListener { action() }
    return this
}
internal fun View.hold(action: () -> Unit) {
    isHapticFeedbackEnabled = false
    setOnLongClickListener { action(); true }
}
internal fun View.pad(x: Int, y: Int = x) = setPadding(x.dp,y.dp,x.dp,y.dp)
internal fun View.pad(l: Int,t: Int,r: Int,b: Int) = setPadding(l.dp,t.dp,r.dp,b.dp)
internal fun Context.row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
internal fun Context.col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
internal fun Context.frame() = FrameLayout(this)
internal fun LinearLayout.put(view: View, w: Int = MATCH, h: Int = WRAP, weight: Float = 0f,
                              gravity: Int = -1, top: Int = 0, side: Int = 0) {
    addView(view, LinearLayout.LayoutParams(w,h,weight).also {
        it.gravity = gravity
        it.setMargins(side.dp,top.dp,side.dp,0)
    })
}
internal fun LinearLayout.space(d: Int = 0) {
    val horizontal = orientation == LinearLayout.HORIZONTAL
    put(Space(context), if (horizontal) d.dp else 1, if(horizontal) 1 else d.dp, if (d==0) 1f else 0f)
}
internal fun FrameLayout.layer(v: View, w: Int = MATCH, h: Int = MATCH,
                               gravity: Int = Gravity.CENTER, hMargin: Int = 0, vMargin: Int = 0) {
    addView(v, FrameLayout.LayoutParams(w,h,gravity).apply { setMargins(hMargin.dp,vMargin.dp,hMargin.dp,vMargin.dp) })
}
// Only the weight varies. Reuse the immutable font faces instead of building a
// new variable font for every row, field and visit to the same menu. No view,
// activity, text, text size or browsing state is held by this process cache.
private val fontFaces = android.util.LruCache<Int, Typeface>(32)

internal fun Context.manrope(weight: Int): Typeface {
    fontFaces.get(weight)?.let { return it }
    val base = resources.getFont(R.font.manrope)
    val paint = Paint().apply {
        typeface = base
        setFontVariationSettings("'wght' $weight")
    }
    return (paint.typeface ?: base).also { fontFaces.put(weight,it) }
}

internal fun Context.label(value: String, size: Int = 15, tint: Int = snow, weight: Int = 550, lines: Int = 1) =
    TextView(this).apply {
        typeface = context.manrope(weight)
        textSize = size.toFloat()
        letterSpacing = if (size >= 23) -.032f else -.01f
        setTextColor(tint)
        includeFontPadding = false
        text = value
        gravity = Gravity.CENTER_VERTICAL
        if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
        if (lines != 1) setLineSpacing(3.dp.toFloat(),1f)
        isSoundEffectsEnabled = false
    }

internal fun Context.field(placeholder: String, value: String = "") = EditText(this).apply {
    typeface = context.manrope(550)
    hint = placeholder
    setTextColor(snow)
    setHintTextColor(sub)
    textSize = 16f
    isSingleLine = true
    imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    background = shape(panel,16,edge)
    pad(16,13)
    setText(value)
    setSelection(value.length)
    isSoundEffectsEnabled = false
    isHapticFeedbackEnabled = false
    minHeight = 48.dp
    isSaveEnabled = false
}
internal fun Context.action(value: String, bg: Int = accent, fg: Int = darkText, onClick: () -> Unit) =
    label(value,15,fg,760,0).apply {
        gravity = Gravity.CENTER
        background = shape(bg,16)
        minHeight = 50.dp
        pad(15,10)
        press(null,onClick)
    }

internal fun Context.scroller(content: View) = ScrollView(this).apply {
    isVerticalScrollBarEnabled = false
    overScrollMode = View.OVER_SCROLL_NEVER
    isFillViewport = true
    addView(content,FrameLayout.LayoutParams(MATCH,WRAP))
}

internal enum class Symbol(val code: String) {
    BACK("M14.5 5L7.5 12L14.5 19"),
    FORWARD("M9.5 5L16.5 12L9.5 19"),
    RETURN("M20 12H4M11 5L4 12L11 19"),
    ADD("M5 12H19M12 5V19"),
    CLOSE("M6 6L18 18M18 6L6 18"),
    MENU("M3.8 6H20.2M3.8 12H20.2M3.8 18H20.2"),
    MORE("M5 12h.1M12 12h.1M19 12h.1"),
    READER("M12 6C8 3.5 4.5 4 2.5 4.6V19C5 18 8.5 18 12 20C15.5 18 19 18 21.5 19V4.6C19.5 4 16 3.5 12 6ZM12 6V20"),
    PAUSE("M8 5H6V19H8ZM18 5H16V19H18Z"),
    CONTENTS("M8 6H21M8 12H21M8 18H21M3 6H3.6M3 12H3.6M3 18H3.6"),
    TYPE("M2 19L7.5 5L13 19M4 14H11M15.5 11Q20.8 8 21 13.4V19M21 14.2C12 13 14 22 21 17.5"),
    MINUS("M5 12H19"),
    CAPTIONS("M5 4H19Q22 4 22 7V17Q22 20 19 20H5Q2 20 2 17V7Q2 4 5 4ZM6 12H10M13 12H18M6 16H8M11 16H18"),
    MUTE("M3 9H7L12 4.5V19.5L7 15H3ZM16 9.5L21 14.5M21 9.5L16 14.5"),
    SEARCH("M18 10.5A7.5 7.5 0 1 1 3 10.5A7.5 7.5 0 1 1 18 10.5M16 16L21 21"),
    STAR("M12 2.6L15 8.6L21.7 9.5L16.85 14.25L18 20.9L12 17.75L6 20.9L7.15 14.25L2.3 9.5L9 8.6Z"),
    BOOKMARK("M5.5 5Q5.5 3 7.5 3H16.5Q18.5 3 18.5 5V21L12 16.8L5.5 21Z"),
    CLOCK("M3 7.5A9.1 9.1 0 1 1 3.5 16M3 3V8H8M12 7.3V12L15.25 14"),
    SHIELD("M12 2.4C9.4 4.2 6.8 4.9 4.1 5.2V11.2Q4.2 18.2 12 21.7Q19.8 18.2 19.9 11.2V5.2C17.2 4.9 14.6 4.2 12 2.4ZM8.4 11.8L11 14.25L15.9 9.3"),
    POPUP("M6.5 3.5H18.5Q21 3.5 21 6V16M5 8H15Q17 8 17 10V18Q17 20 15 20H5Q3 20 3 18V10Q3 8 5 8ZM8 12L12 16M12 12L8 16"),
    ARROW("M5 19L19 5M8 5H19V16"),
    LOCK("M7 10V8A5 5 0 1 1 17 8V10M6.5 10H17.5Q20 10 20 12.5V18Q20 20.5 17.5 20.5H6.5Q4 20.5 4 18V12.5Q4 10 6.5 10M12 14V16.5"),
    HOME("M3.5 10L12 3L20.5 10V19Q20.5 21 18.5 21H14.5V14H9.5V21H5.5Q3.5 21 3.5 19Z"),
    RELOAD("M20.6 7.5A9 9 0 1 0 20.6 15.5M20.6 3V8H15.6"),
    EDIT("M4 16L16.75 3.25Q18 2 19.3 3.25L20.75 4.7Q22 6 20.75 7.25L8 20L3 21ZM14.5 5.5L18.5 9.5"),
    CHECK("M4.5 12L10 17.3L19.5 6.8"),
    PRIVATE("M3 11L6 10Q8.5 9.2 12 11Q15.5 9.2 18 10L21 11L20 16Q17 20 14 16L12 14L10 16Q7 20 4 16ZM6 6.7L8 3L12 4L16 3L18 6.7"),
    SHARE("M9 12A3 3 0 1 1 3 12A3 3 0 1 1 9 12M21 5A3 3 0 1 1 15 5A3 3 0 1 1 21 5M21 19A3 3 0 1 1 15 19A3 3 0 1 1 21 19M8.6 10.5L15.4 6.5M8.6 13.5L15.4 17.5"),
    COPY("M5 15H4Q2.5 15 2.5 13V5Q2.5 3 4.5 3H13Q15 3 15 5M10 8H19Q21 8 21 10V19Q21 21 19 21H10Q8 21 8 19V10Q8 8 10 8Z"),
    CLIP("M9 5H6Q4 5 4 7V19Q4 21 6 21H18Q20 21 20 19V7Q20 5 18 5H15M9 3H15V7H9ZM8 11H16M8 15H13"),
    DOWNLOAD("M12 3V15M7 10L12 15L17 10M4 15V19Q4 21 6 21H18Q20 21 20 19V15"),
    DELETE("M3.5 6H20.5M9 6V3H15V6M6 6L7 20Q7 21 8.5 21H15.5Q17 21 17 20L18 6M10 10V17M14 10V17"),
    SETTINGS("M3 6H9M13 6H21M3 17H14M18 17H21M13 6A2.5 2.5 0 1 1 8 6A2.5 2.5 0 1 1 13 6M18.5 17A2.5 2.5 0 1 1 13.5 17A2.5 2.5 0 1 1 18.5 17"),
    MONITOR("M4 4H20Q22 4 22 6V15Q22 17 20 17H4Q2 17 2 15V6Q2 4 4 4ZM8 21H16M12 17V21"),
    GLOBE("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12M3 12H21M12 3C6.5 7 6.5 17 12 21C17.5 17 17.5 7 12 3"),
    INFO("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12M12 11V16M12 7.6L12 7.7"),
    WARNING("M10.25 4Q12 1 13.75 4L21.5 18Q23 21 20 21H4Q1 21 2.5 18ZM12 9V13M12 17V17.1"),
    UP("M6 15L12 9L18 15"),
    DOWN("M6 9L12 15L18 9"),
    TABS("M7 3H17Q21 3 21 7V17Q21 21 17 21H7Q3 21 3 17V7Q3 3 7 3Z"),
    BROKEN("M8 8V3M16 8V3M5 9H19V11.5Q19 18 12 18Q5 18 5 11.5ZM12 18V22");
    val path by lazy { PathParser.createPathFromPathData(code) }
}

internal class Glyph @JvmOverloads constructor(
    context: Context, var symbol: Symbol=Symbol.GLOBE, var tint: Int=snow, val side: Int=23
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    override fun onDraw(canvas: Canvas) {
        val d = minOf(side.dp,width,height).toFloat()
        canvas.translate((width-d)/2,(height-d)/2)
        canvas.scale(d/24,d/24)
        paint.strokeWidth = if(symbol == Symbol.MORE) 3.4f else 1.85f
        paint.color = tint
        canvas.drawPath(symbol.path,paint)
    }
}
internal fun Context.glyph(symbol: Symbol, tint: Int = snow, side: Int = 23) = Glyph(this,symbol,tint,side)
internal fun Context.button(symbol: Symbol, description: String, tint: Int = snow, side: Int = 23, click: () -> Unit) =
    glyph(symbol,tint,side).apply { press(description,click) }

internal class Badge @JvmOverloads constructor(
    context: Context, val domain: String="", private val title: String="", val inner: Int=28
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF(3.8f,3.8f,28.2f,28.2f)
    private val brand = when {
        domain == "google.com" || domain == "www.google.com" -> 1
        domain == "youtube.com" || domain == "m.youtube.com" || domain == "www.youtube.com" -> 2
        domain == "es.wikipedia.org" || domain == "www.wikipedia.org" -> 3
        domain == "reddit.com" || domain == "www.reddit.com" -> 4
        else -> 0
    }
    val surface get() = when (brand) {
        0 -> color("213B4D")
        4 -> color("FF520F")
        else -> color("F6F8F9")
    }
    override fun onDraw(canvas: Canvas) {
        val size = minOf(inner.dp,width,height).toFloat()
        canvas.translate((width - size)/2,(height - size)/2)
        canvas.scale(size/32,size/32)
        fun fill(c: Int) { paint.style = Paint.Style.FILL; paint.color = c }
        when (brand) {
            1 -> {
                paint.strokeWidth = 6f
                paint.style = Paint.Style.STROKE
                fun arc(c: String, a: Float, angle: Float) {
                    paint.color = color(c); canvas.drawArc(bounds,a,angle,false,paint)
                }
                arc("EA4335",204f,111f); arc("FBBC05",152f,53f); arc("34A853",49f,105f)
                arc("4285F4",0f,51f)
                fill(color("4285F4")); canvas.drawRect(16f,13.8f,31.2f,19.3f,paint)
            }
            2 -> {
                fill(color("FF0033")); canvas.drawRoundRect(.1f,5.1f,31.9f,26.9f,6f,6f,paint)
                fill(Color.WHITE); canvas.drawPath(PathParser.createPathFromPathData("M13 10.9L22 16L13 21.1Z"),paint)
            }
            3 -> {
                fill(Color.BLACK); paint.textAlign = Paint.Align.CENTER; paint.textSize = 31f
                paint.typeface = Typeface.SERIF
                canvas.drawText("W",16f,27f,paint)
            }
            4 -> {
                fill(Color.WHITE)
                canvas.drawOval(2f,8.7f,30f,28.6f,paint)
                canvas.drawCircle(3.4f,15f,3.4f,paint); canvas.drawCircle(28.6f,15f,3.4f,paint)
                canvas.drawCircle(25.2f,4.9f,2.9f,paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.75f; paint.strokeCap = Paint.Cap.ROUND
                canvas.drawPath(PathParser.createPathFromPathData("M15 11L17 3L25 5"),paint)
                fill(color("FF520F"))
                canvas.drawCircle(10.3f,17.1f,2.3f,paint); canvas.drawCircle(21.7f,17.1f,2.3f,paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.6f
                canvas.drawPath(PathParser.createPathFromPathData("M11 22Q16 26 21 22"),paint)
            }
            else -> {
                fill(accent); paint.textAlign = Paint.Align.CENTER; paint.textSize = 24f
                paint.typeface = Typeface.DEFAULT_BOLD
                canvas.drawText((title.ifEmpty { domain }.take(1)).uppercase(),16f,24.5f,paint)
            }
        }
    }
}

/** Keep the mode legible even when Android ellipsizes a very long domain. */
internal class AddressTag(context: Context, private val label: String, privateMode: Boolean) : android.graphics.drawable.Drawable() {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (privateMode) purple else coral
        typeface = context.resources.getFont(R.font.manrope)
        textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,12f,
            context.resources.displayMetrics)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(if (privateMode) "352F4B" else "422D35") }
    override fun getIntrinsicWidth() = textPaint.measureText(label).roundToInt()+14.dp
    override fun getIntrinsicHeight() = (textPaint.descent()-textPaint.ascent()).roundToInt()+8.dp
    override fun draw(canvas: Canvas) {
        val box = RectF(bounds)
        canvas.drawRoundRect(box,12.dp.toFloat(),12.dp.toFloat(),fill)
        val baseline = box.centerY()-(textPaint.ascent()+textPaint.descent())/2f
        canvas.drawText(label,box.left+7.dp,baseline,textPaint)
    }
    override fun setAlpha(alpha: Int) { fill.alpha=alpha; textPaint.alpha=alpha }
    override fun setColorFilter(filter: ColorFilter?) { textPaint.colorFilter=filter }
    @Deprecated("Deprecated by Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
