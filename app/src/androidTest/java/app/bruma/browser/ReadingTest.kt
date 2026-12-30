package app.bruma.browser

import android.os.SystemClock
import android.view.View
import android.util.Log
import androidx.webkit.WebViewCompat
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import android.webkit.WebView
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadingTest : PageScenario() {
    private fun action(description: String) {
        eventually(description,3500) {
            ui { a ->
                val v = a.overlay?.let { view -> allViews(view).find {
                    it.contentDescription==description && it.isShown && it.isEnabled
                } }
                v?.performClick()==true
            }
        }
    }
    private fun read() {
        ui { it.menu() }
        click("Modo de lectura")
        eventually("lector abierto",6500) { ui { it.reader!=null && it.reader!!.list.childCount>0 } }
    }
    private fun index() = ui {
        (it.reader!!.list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()
    }
    private fun closeReader() {
        action("Volver a la página")
        ui { a ->
            assertNull(a.overlay)
            assertNull(a.reader)
            assertNull(a.input)
            assertEquals(1,a.root.childCount)
            assertNotEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,a.shell.importantForAccessibility)
        }
        assertSilent()
    }

    @Test fun returnsToTheSameDocumentWithScrollFormsAndPlaybackUntouched() {
        val web = open("/articulo")
        eval(web,"window.original=41;document.querySelector('input').value='original';scrollTo(0,740);true")
        eventually("posición inicial") { ui { web.scrollY>0 } }
        val top=ui { web.scrollY }
        val previous = ui { it.current.document }
        read()
        assertTrue(hasLabel("Cartas desde el río"))
        assertTrue(hasLabel("Español"))
        ui { a ->
            assertEquals(1,a.tabs.size)
            assertEquals(1,allViews(a.root).filterIsInstance<WebView>().count())
            assertTrue(a.verifySilence())
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,a.shell.importantForAccessibility)
        }
        closeReader()
        assertSame(web,current())
        assertEquals(previous,ui { it.current.document })
        assertEquals(top,ui { web.scrollY })
        assertEquals("true",eval(web,"original===41 && document.querySelector('input').value==='original'"))
    }

    @Test fun onlyVisibleProseAndSafeLinksAreReturned() {
        val web = open("/articulo")
        val script=app.assets.open("reader.js").bufferedReader().use { it.readText() }
        val raw=eval(web,"$script(location.href)")
        val data=(DocumentReply.parse(DocumentAction.READER,raw) as DocumentReply.Reading).article
        assertEquals("Cartas desde el río",data.title)
        assertEquals("es",data.language)
        listOf("Texto reservado","Publicidad ajena","Secreto","Borrador personal","Inicio del portal","Invisible",
            "Pie de página","dato local","mailto:","javascript:").forEach { assertFalse(it,raw.contains(it)) }
        assertEquals(listOf("El sendero","La desembocadura"),data.body.filter { it.heading }.map { it.text })
        assertEquals(listOf("seguir a pie","Vídeo local"),data.body.flatMap { p ->
            p.links.map { p.text.substring(it.start,it.end) }
        })
        assertEquals(listOf(site+"/estable",site+"/cine"),data.body.flatMap { p -> p.links.map { it.destination } })
        assertTrue(data.body.any { it.type=="quote" })
        assertEquals(2,data.body.count { it.type=="li" })
        assertTrue(data.body.any { it.type=="pre" && it.text=="agua < cielo" })
        assertSilent()
    }

    @Test fun sectionsAndTemporaryPositionAreScopedToOneDocument() {
        val web=open("/articulo")
        read()
        action("Índice y enlaces")
        click("La desembocadura")
        eventually("última sección") { index()>8 && hasLabel("La desembocadura") }
        val row=index()
        closeReader()
        assertEquals(row,ui { it.current.readingSpot!!.row })
        read()
        eventually("posición de lectura") { index()==row }
        action("Índice y enlaces")
        click("Principio del artículo")
        eventually("título") { index()==0 }
        action("Índice y enlaces")
        click("La desembocadura")
        eventually("capítulo final") { index()>8 }
        closeReader()
        eval(web,"history.pushState({},'', '/capitulo-nuevo');true")
        eventually("ruta nueva") { ui { it.current.source.endsWith("/capitulo-nuevo") && it.current.readingSpot==null } }
        read()
        assertEquals(0,index())
        closeReader()
    }

    @Test fun findOnlySearchesLocalTextAndRestoresItsPosition() {
        val web=open("/articulo")
        read()
        action("Buscar en el artículo")
        ui { it.input!!.setText("NARANJA") }
        eventually("resultado local") { hasLabel("1 de 1") && index()>8 }
        ui { it.input!!.setText("inexistente") }
        eventually("ningún resultado") { hasLabel("Sin resultados") }
        ui { it.input!!.setText("brújula") }
        eventually("primera aparición") { hasLabel("1 de 10") }
        action("Coincidencia anterior")
        eventually("última aparición") { hasLabel("10 de 10") && index()>8 }
        action("Coincidencia siguiente")
        eventually("vuelta al inicio") { hasLabel("1 de 10") && index()<4 }
        ui { it.navigateBack() }
        assertTrue(ui { it.reader!=null && it.input==null })
        assertEquals("0",eval(web,"scrollY"))
        closeReader()
    }

    @Test fun fontFacesAreReusableWithoutSharingViewStateOrChangingMetrics() {
        ui { a ->
            for (weight in listOf(510,550,660,760)) {
                val face = a.manrope(weight)
                val first = a.label("El río",16,weight=weight)
                val second = a.label("Otra orilla",24,weight=weight)
                assertSame(face,a.manrope(weight))
                assertSame(face,first.typeface)
                assertSame(face,second.typeface)
                assertNotSame(first,second)
                assertTrue(second.textSize>first.textSize)
                first.text = ""
                assertEquals("Otra orilla",second.text.toString())
                val original = TextView(a).apply {
                    typeface = resources.getFont(R.font.manrope)
                    fontVariationSettings = "'wght' $weight"
                    textSize = 24f
                    letterSpacing = second.letterSpacing
                }
                val sample = "Ajustes · Agüita 123, mañana y acción"
                assertEquals(original.paint.measureText(sample),second.paint.measureText(sample),.05f)
                assertEquals(original.paint.ascent(),second.paint.ascent(),.05f)
                assertEquals(original.paint.descent(),second.paint.descent(),.05f)
            }
            assertSame(a.manrope(550),a.field("Buscar").typeface)
        }
    }

    @Test fun preferencesPersistInNormalAndAreTransientInPrivate() {
        val web=open("/articulo")
        ui { it.store.prefs.edit().remove("readerSize").remove("readerPaper").remove("readerSerif").apply() }
        read()
        action("Ajustar lectura")
        assertTrue(hasLabel("Letra · 20"))
        action("Aumentar letra")
        click("Papel")
        click("Manrope")
        click("Listo")
        assertFalse(hasLabel("Letra · 22"))
        assertEquals(1,ui { (it.overlay as ViewGroup).childCount })
        closeReader()
        val style=ui { it.store.prefs.all.filterKeys { k -> k.startsWith("reader") } }
        assertEquals(mapOf("readerSize" to 22,"readerPaper" to true,"readerSerif" to false),style)
        open("/articulo",true)
        read()
        action("Ajustar lectura")
        assertTrue(hasLabel("Letra · 22"))
        assertTrue(hasLabel("lectura privada"))
        action("Reducir letra")
        click("Noche")
        click("Serif")
        ui { it.navigateBack(); it.navigateBack() }
        assertEquals(style,ui { it.store.prefs.all.filterKeys { k -> k.startsWith("reader") } })
        read()
        action("Ajustar lectura")
        assertTrue(hasLabel("Letra · 22"))
        ui { it.closeTab(it.current) }
        assertSame(web,current())
        assertTrue(ui { it.reader==null && it.overlay==null && it.root.childCount==1 })
        assertSilent()
    }

    @Test fun linksRequireAChoiceAndStayInsideThePrivateProfile() {
        open("/estable")
        val web = open("/articulo",true)
        read()
        action("Índice y enlaces")
        click("seguir a pie")
        assertTrue(hasLabel("Abrir en otra pestaña privada"))
        assertTrue(hasLabel(site+"/estable"))
        click("Cancelar")
        assertTrue(hasLabel("Enlaces del artículo"))
        assertSame(web,current())
        assertEquals(2,ui { it.tabs.size })
        click("seguir a pie")
        click("Abrir enlace")
        waitPage("/estable")
        ui { a ->
            assertTrue(a.current.privateMode)
            assertEquals(3,a.tabs.size)
            assertEquals(2,a.count(true))
            assertNull(a.reader)
            assertTrue(a.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            assertTrue(a.tabs.filter { it.privateMode }.all { it.thumbnail==null })
        }
        assertSilent()
    }

    @Test fun keyboardFocusCannotEscapeThroughTheArticleOrTheActivePanel() {
        val web=open("/articulo")
        read()
        val button=ui { a ->
            assertFalse(web.requestFocusFromTouch())
            val view=allViews(a.overlay!!).first { it.contentDescription=="Ajustar lectura" }
            assertTrue(view.requestFocusFromTouch())
            view
        }
        action("Índice y enlaces")
        ui {
            assertFalse(button.requestFocusFromTouch())
            assertFalse(web.requestFocusFromTouch())
            it.navigateBack()
            assertTrue(button.requestFocusFromTouch())
        }
        closeReader()
        assertTrue(ui { web.requestFocusFromTouch() })
    }

    @Test fun tappingAnInlineLinkOpensOnlyTheNativeConfirmation() {
        val web=open("/articulo")
        read()
        action("Índice y enlaces")
        click("El sendero")
        eventually("párrafo enlazado") { hasLabel("seguir a pie") }
        test.waitForIdleSync()
        val (x,y)=ui { a ->
            val text=allViews(a.reader!!.list).filterIsInstance<TextView>().first { "seguir a pie" in it.text }
            val position=IntArray(2).also(text::getLocationOnScreen)
            val char=text.text.indexOf("seguir")+2
            val line=text.layout.getLineForOffset(char)
            val vertical=(text.layout.getLineTop(line)+text.layout.getLineBottom(line))/2f
            Pair(position[0]+text.totalPaddingLeft+text.layout.getPrimaryHorizontal(char),
                position[1]+text.totalPaddingTop+vertical)
        }
        tapScreen(x,y)
        eventually("confirmación nativa") { hasLabel("Abrir en otra pestaña") && hasLabel(site+"/estable") }
        assertEquals(1,ui { it.tabs.size })
        click("Cancelar")
        assertSame(web,current())
        assertTrue(ui { it.reader!=null })
        closeReader()
    }

    @Test fun readerDoesNotSuspendTheWatchdogOnAnIdlePage() {
        val web=open("/articulo",true)
        read()
        // Inject a fault only into an idle synthetic page with no media.
        val repairs=ui { a ->
            WebViewCompat.setAudioMuted(web,false)
            assertFalse(WebViewCompat.isAudioMuted(web))
            a.current.restoredMute
        }
        eventually("vigilancia con lector") { ui { a ->
            a.current.restoredMute>repairs && WebViewCompat.isAudioMuted(web) && a.reader!=null
        } }
        assertTrue(hasLabel("Cartas desde el río"))
        closeReader()
    }

    @Diagnostic @Test fun measureReaderWindows() {
        val web=open("/articulo")
        for (count in listOf(12,450)) {
            assertEquals("true",eval(web,"""(() => {
                const root=document.querySelector('article')
                const copy=root.querySelector('p').textContent.slice(0,150)
                root.replaceChildren(root.querySelector('h1'))
                for (let i=0;i<$count;i++) {
                    const p=document.createElement('p')
                    p.textContent=i+' '+copy
                    root.append(p)
                }
                return true
            })()"""))
            val times=mutableListOf<Long>()
            var visible=0
            repeat(6) { attempt ->
                ui { it.menu() }
                test.waitForIdleSync()
                val begin=SystemClock.elapsedRealtimeNanos()
                ui { it.requestDocument(DocumentAction.READER) }
                val until=SystemClock.elapsedRealtime()+6500
                do {
                    visible=ui { it.reader?.list?.childCount ?: 0 }
                    if (visible>0) break
                    SystemClock.sleep(4)
                } while (SystemClock.elapsedRealtime()<until)
                if (attempt>0) times.add((SystemClock.elapsedRealtimeNanos()-begin)/1000)
                assertTrue(visible in 1..count)
                assertEquals(count+2,ui { it.reader!!.list.adapter!!.itemCount })
                assertEquals(1,ui { allViews(it.root).filterIsInstance<WebView>().count() })
                closeReader()
            }
            Log.i("BrumaCheck","READ paragraphs=$count visible=$visible elapsedUs="+times.joinToString(","))
        }
    }

    @Test fun missingAmbiguousLengthAndModalAreExplainedWithoutLeaving() {
        for ((path,message) in listOf("/estable" to "No encontré un artículo",
            "/varios-articulos" to "Hay varios artículos","/articulo-grande" to "demasiado extensa",
            "/articulo-modal" to "Cierra primero")) {
            val web=open(path)
            ui { it.menu() }
            click("Modo de lectura")
            eventually(message,6500) { hasLabel(message) }
            assertTrue(ui { it.pageRequest==null && it.reader==null })
            click("Volver a la página")
            assertNull(ui { it.overlay })
            assertSame(web,current())
            assertSilent()
        }
    }

    @Test fun requestCannotCrossDismissalReloadOrTabChange() {
        val web=open("/articulo")
        ui { a ->
            a.menu()
            a.requestDocument(DocumentAction.READER)
            a.navigateBack()
            assertNull(a.pageRequest)
        }
        SystemClock.sleep(280)
        assertNull(ui { it.overlay })
        val old=ui { it.current.document }
        ui { a ->
            a.menu()
            a.requestDocument(DocumentAction.READER)
            a.engine.reload(a.current)
        }
        eventually("nuevo documento") { ui { it.current.document!=old && it.current.guardConfirmed } }
        assertTrue(ui { it.reader==null && it.pageRequest==null })
        ui { it.dismiss() }
        read()
        action("Ajustar lectura")
        eval(web,"history.pushState({},'', '/otra-ruta');true")
        eventually("se descarta la lectura anterior") { ui { it.reader==null && it.root.childCount==1 } }
        ui { a ->
            a.menu()
            a.requestDocument(DocumentAction.READER)
            a.newTab(false)
        }
        SystemClock.sleep(200)
        assertTrue(ui { it.reader==null && it.pageRequest==null && it.overlay==null && it.current.home })
        assertSilent()
    }

    @Test fun backgroundReturnRechecksGuardAndKeepsPrivateWindowSecure() {
        open("/articulo-rtl",true)
        read()
        assertTrue(hasLabel("على ضفاف النهر"))
        scene.moveToState(Lifecycle.State.STARTED)
        assertTrue(ui { it.current.paused && it.reader!=null })
        scene.moveToState(Lifecycle.State.RESUMED)
        eventually("vuelta privada verificada") { ui { it.current.guardConfirmed && !it.current.paused } }
        assertTrue(ui { it.reader!=null && it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE!=0 })
        assertFalse(ui { it.store.prefs.all.values.any { v -> v.toString().contains("على ضفاف") } })
        closeReader()
    }

    @Test fun longIndexCreatesOnlyVisibleRowsAndASectionJumpStillWorks() {
        val web=open("/articulo")
        assertEquals("true",eval(web,"""(() => {
            const article=document.querySelector('article');
            for (let i=0;i<75;i++) {
                const h=document.createElement('h2');h.textContent='Etapa '+i;
                const p=document.createElement('p');p.textContent='En la montaña hay una fuente que lleva el agua hasta el valle. '.repeat(4);
                article.append(h,p)
            }
            return true
        })()"""))
        read()
        action("Índice y enlaces")
        eventually("índice largo") {
            ui { a ->
                val views=allViews(a.overlay!!).filterIsInstance<androidx.recyclerview.widget.RecyclerView>()
                val index=views.firstOrNull { it!==a.reader!!.list } ?: return@ui false
                if (index.childCount==0) return@ui false
                assertTrue(index.childCount < 30)
                assertTrue(index.adapter!!.itemCount>75)
                index.scrollToPosition(77)
                true
            }
        }
        click("Etapa 74")
        eventually("última etapa") { index()>145 && hasLabel("Etapa 74") }
        closeReader()
    }

    @Test fun decoderRejectsMismatchedTruncatedOrOutOfBoundsResults() {
        val text = "a".repeat(240)
        val valid = """["article","t","es",[["p","$text",[]]]]"""
        val unsafe = """["article","t","es",[["p","$text",[[2,6,"intent://player"]]]]]"""
        val previous = DocumentReply.parse(DocumentAction.READER,unsafe) as DocumentReply.Reading
        assertTrue(previous.article.body.single().links.isEmpty())
        for (value in listOf("""["paused",1,1,1]""",valid.dropLast(1),valid+valid,
            valid.replace("\"p\"","\"html\""),valid.replace("[]","""[[0,241,"https://example.invalid"]]"""),
            valid.replace("[]","""[[0,6,"https://x.com"],[3,7,"https://x.com"]]"""),
            "a".repeat(220_000))) {
            assertTrue(runCatching { DocumentReply.parse(DocumentAction.READER,value) }.isFailure)
        }
        for (value in listOf(valid,"""["paused",1,2,2]""","""["paused",0,0,1]""","""["paused","1",1,1]""")) {
            assertTrue(runCatching { DocumentReply.parse(DocumentAction.PAUSE,value) }.isFailure)
        }
    }
}
