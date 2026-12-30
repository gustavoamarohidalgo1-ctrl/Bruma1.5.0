package app.bruma.browser

import android.content.Context
import android.graphics.*
import android.view.View
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import kotlin.math.*
import kotlin.random.Random

/** Original night landscape. Rendered once at the actual aspect ratio, cached across new tabs. */
internal class Landscape @JvmOverloads constructor(context: Context, private val night: Boolean=false) : View(context) {
    private var picture: Bitmap? = null
    private val destination = Rect()
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        if (w <= 0 || h <= 0) return
        destination.set(0,0,w,h)
        picture = createBitmap(w.coerceAtMost(1500),h.coerceAtMost(1300),Bitmap.Config.ARGB_8888)
        val dest = picture!!
        drawScene(Canvas(dest),dest.width.toFloat(), dest.height.toFloat())
    }
    override fun onDraw(canvas: Canvas) {
        picture?.let { canvas.drawBitmap(it,null,destination,null) }
    }

    private fun drawScene(c: Canvas, w: Float, h: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val r = Random(35433)
        val unit = h / 360f
        c.scale(unit,unit)
        val width = w / unit
        val cx = width / 2f
        val moonX = cx + min(57f,width*.135f)
        val moonY = 119f
        fun tint(a: String,b: String) = color(if (night) b else a)
        fun solid(col: Int, alpha: Int = 255) {
            p.style = Paint.Style.FILL
            p.shader = null
            p.color = col; p.alpha = alpha
        }
        fun sky(top: Float, bottom: Float, colors: IntArray, stops: FloatArray? = null) {
            p.alpha = 255
            p.shader = LinearGradient(0f,top,0f,bottom,colors,stops,Shader.TileMode.CLAMP)
            c.drawRect(0f,top,width,bottom,p)
        }
        fun glow(x: Float,y: Float, radius: Float, col: Int, opacity: Int) {
            val clear = col and 0xffffff
            p.shader = RadialGradient(x,y,radius,intArrayOf(col,clear),null,Shader.TileMode.CLAMP)
            p.alpha = opacity
            c.drawCircle(x,y,radius,p)
        }
        sky(0f,222f,intArrayOf(tint("0A192C","14172D"),tint("142E49","29244F"),tint("256481","59598D"),
            tint("57B5C3","B897D3"),tint("BAE6D7","FBD3CE")),floatArrayOf(0f,.29f,.62f,.83f,1f))
        glow(cx-122,135f,135f,tint("426BD9","724DCE"),97)
        glow(moonX,145f,120f,tint("50FDDA","D4ACFF"),87)

        // Use a constant slope so neighboring rays blend rather than cross.
        val aurora = tint("76FFD1","E5B6FF")
        for (i in 0..(width*1.8f).toInt()) {
            val x = i/1.8f
            val a = (x-cx)/212f
            val y = 117f + 24f*sin(a*3.6f) + 25f*sin(a*4.4f - .45f) + 9f*cos(a*8)
            val dy = (83f+8f*r.nextFloat()+18f*cos(a*12))
            p.shader = LinearGradient(x,y-dy,x,y+10f,intArrayOf(aurora and 0xffffff,aurora,aurora and 0xffffff),
                floatArrayOf(0f,.89f,1f),Shader.TileMode.CLAMP)
            p.strokeWidth=1.12f
            p.alpha = (5+((sin(a*5f-.7f)+1)*12f+r.nextFloat()*7f+4f*cos(a*46f))).toInt()
            c.drawLine(x-(dy+10f)*.14f,y-dy,x,y+10f,p)
        }

        repeat((width*0.38f).toInt()) {
            val x = r.nextFloat()*width; val y = r.nextFloat()*157f
            val size = .25f + .8f * r.nextFloat().pow(5)
            solid(Color.WHITE,60+r.nextInt(155))
            c.drawCircle(x,y,size,p)
            if(size > .87f) {
                c.drawOval(x-2.1f,y-.25f,x+2.1f,y+.25f,p)
                c.drawOval(x-.25f,y-2.1f,x+.25f,y+2.1f,p)
            }
        }
        val moon = tint("DDFFF0","FFF0ED")
        glow(moonX,moonY,78f,moon,86)
        glow(moonX,moonY,42f,moon,92)
        solid(moon,32); c.drawCircle(moonX,moonY,30f,p)
        solid(moon,246); c.drawCircle(moonX,moonY,22.7f,p)
        repeat(11) {
            val x = moonX + r.nextFloat()*26f - 13f
            val y = moonY + r.nextFloat()*26f - 13f
            solid(tint("B1E8D2","D2BACF"),44); c.drawCircle(x,y,1f+r.nextFloat()*3f,p)
        }
        // Distant stratus clouds.
        repeat(48) {
            val x = r.nextFloat()*width
            val y = 132f+r.nextFloat()*59f
            solid(moon,13+r.nextInt(24))
            c.drawOval(x-18f,y,x+r.nextFloat()*66f,y+.45f+r.nextFloat()*1.3f,p)
        }
        val water = 224f
        fun mountain(y: Float,seed: Float,range: Float,col: Int,shade: Int, trees: Float) {
            val line = Path()
            line.moveTo(0f,water+2)
            var jitter = 0f
            for (x in 0..width.toInt()+1) {
                val dx = x - cx
                val fold = abs(sin(dx/64f + seed*2f))
                jitter = jitter*.87f + (r.nextFloat()-.5f)*2.5f
                val top = y + sin(dx/40f + seed)*range*.3f + fold*range*.4f -
                    min(1f,abs((x - moonX)/208f))*range*.86f + jitter + 3f*sin(dx/6f+seed)
                line.lineTo(x.toFloat(),top)
                if (trees>0) {
                    val peak = trees*(.06f+r.nextFloat().pow(3))
                    line.lineTo(x+.25f,top-peak); line.lineTo(x+.5f,top)
                }
            }
            line.lineTo(width+1,water+2); line.close()
            solid(col)
            p.shader = LinearGradient(0f,y-range*.6f,0f,water,col,shade,Shader.TileMode.CLAMP)
            c.drawPath(line,p)
        }
        mountain(169f,2.1f,46f,tint("477596","776495"),tint("98D6D2","DDAFD1"),0f)
        mountain(186f,1.42f,37f,tint("285275","474470"),tint("65ABBA","937DAD"),0f)
        mountain(204f,-1.2f,41f,tint("173C57","262F58"),tint("478292","665383"),3.1f)
        mountain(215f,2.5f,28f,tint("10324B","212945"),tint("2C5C71","51436C"),4f)

        val horizon = tint("68BED0","A78BC6")
        sky(water,360f,intArrayOf(horizon,tint("295575","554773"),ink),floatArrayOf(0f,.32f,1f))
        for (i in 0..1100) {
            val x = r.nextFloat()*width
            val f = r.nextFloat()
            val y = water + 91*f
            solid(if (i%3==0) horizon else ink,r.nextInt(12,60))
            c.drawRect(x,y,x+2+r.nextFloat()*22f,y+.28f+f*.6f,p)
        }
        glow(moonX,water+7,40f,moon,64)
        for (i in 0..200) {
            val t = r.nextFloat()
            val x = moonX+(r.nextFloat()-.5f)*(15f+t*70f)
            val y = water + 75*t*t
            solid(moon,(r.nextInt(55,155)*(1f-t)).toInt())
            c.drawOval(x-2,y,x+1+r.nextFloat()*13,y+.4f+t*.9f,p)
        }

        fun pine(x:Float, base: Float, height: Float, col:Int) {
            solid(col)
            val path = Path()
            path.moveTo(x,base-height)
            for (s in listOf(-1,1)) {
                if (s==1) path.moveTo(x,base-height)
                for (branch in 1..11) {
                    val f = branch/12f
                    val spread = height*(.016f+f*.129f)*s
                    val by = base-height+f*height
                    path.lineTo(x+spread*(.78f+r.nextFloat()*.4f),by+height*.035f)
                    path.lineTo(x+spread*.43f,by)
                }
                path.lineTo(x,base)
                path.close()
            }
            c.drawPath(path,p)
            c.drawRect(x-height*.009f,base-height,x+height*.009f,base,p)
        }
        fun cape(left: Boolean, extent: Float, floor: Float, col: Int, trees: Float) {
            val path = Path()
            fun screen(x:Float) = if(left) x else width-x
            path.moveTo(screen(0f),floor)
            for (ix in 0..extent.toInt()) {
                val f = ix/extent
                val x = screen(ix.toFloat())
                val y = floor - (1f-f).pow(1.3f)*(21+6*sin(f*11f)) - r.nextFloat()*.85f
                path.lineTo(x,y)
                if(ix%2==0 && f<.98f) {
                    val height = (1f-f).pow(.92f)*(r.nextFloat()*trees+trees*.19f)+r.nextFloat()*3
                    pine(x,y+min(3.6f, height*.19f),height,col)
                }
            }
            path.lineTo(screen(extent),floor)
            path.close()
            solid(col)
            c.drawPath(path,p)
            p.alpha = 78
            c.withTranslation(0f,1.7f*floor) {
                scale(1f,-.7f)
                drawPath(path,p)
            }
        }
        cape(true,width*.49f,230f,tint("143348","302D4F"),41f)
        cape(false,width*.24f,237f,tint("0E2637","231F37"),56f)
        cape(true,width*.34f,248f,tint("0B2032","171C32"),62f)
        // Small lit cabin on the near shore.
        val bx = width*.196f
        solid(color("0B1929"))
        c.drawRect(bx,226f,bx+23f,238f,p)
        val roof = Path().apply {
            moveTo(bx-3,227f);lineTo(bx+5,220f);lineTo(bx+19,220f)
            lineTo(bx+26,227f); close()
        }
        c.drawPath(roof,p)
        for (dx in listOf(2f,7f,16f)) {
            glow(bx+dx,231f,8f,color("FFD58F"),100)
            solid(color("FFE0A3")); c.drawRect(bx+dx,229f,bx+dx+2.5f,233f,p)
        }
        repeat(17) {
            val y=249+r.nextFloat()*22
            val x=bx+3+r.nextFloat()*16
            solid(color("FFD29C"),r.nextInt(18,89))
            c.drawRect(x,y,x+1+r.nextFloat()*4,y+.7f,p)
        }
        for (x in listOf(4f,19f,width-7f,width-24f)) {
            pine(x,337f,if(x<10 || x>width-15) 179f else 144f,ink)
        }
        sky(249f,360f,intArrayOf(ink and 0xffffff,ink,ink),floatArrayOf(0f,.84f,1f))
        sky(0f,85f,intArrayOf((ink and 0xffffff) or 0x9A000000.toInt(),ink and 0xffffff))
    }
}
