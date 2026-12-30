package app.bruma.browser

import android.view.Gravity
import android.view.View
import android.widget.TextView
import java.lang.ref.WeakReference
import android.widget.LinearLayout
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatted(value: Long) = NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-PE")).format(value)
private fun date(time: Long) = SimpleDateFormat("d MMM yyyy",Locale.forLanguageTag("es")).format(Date(time))

private fun TextView.observeStats(format: () -> String) {
    val update: () -> Unit = { text = format() }
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { Statistics.subscribe(update); update() }
        override fun onViewDetachedFromWindow(v: View) { Statistics.unsubscribe(update) }
    })
}

private fun BrowserActivity.observeFilterPanel(refresh: () -> Unit) {
    val visible = overlay ?: return
    val callback: () -> Unit = {
        if (visible===overlay && !isDestroyed && !isFinishing) refresh()
    }
    Filters.observeUpdates(callback)
    overlayCleanup = { Filters.forgetUpdates(callback) }
}

private fun LinearLayout.breakdown(stats: Counts, privateMode: Boolean) {
    val ctx = context
    val stack = ctx.largeText || ctx.resources.configuration.screenWidthDp < 350
    val group = (if (stack) ctx.col() else ctx.row()).apply { background=shape(panel,17); pad(if (stack) 15 else 6,14) }
    fun column(title:String, number:()->Long, color:Int) {
        val total = ctx.label(formatted(number()),if (stack) 16 else 20,color,780,0).apply {
            gravity = Gravity.CENTER
            observeStats { formatted(number()) }
        }
        val caption = ctx.label(title,if (stack) 14 else 12,sub,550,0)
        if (stack) {
            val row = ctx.row()
            row.put(caption,0,WRAP,1f)
            row.put(total,0,WRAP,.55f)
            group.put(row,top=4)
        } else {
            group.put(ctx.col().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                put(total)
                put(caption.apply { gravity=Gravity.CENTER },top=4)
            },0,WRAP,1f)
        }
    }
    column("Anuncios",{stats.ads},if (privateMode) purple else accent)
    column("Rastreadores",{stats.trackers},if (privateMode) accent else purple)
    column("Ventanas",{stats.popups},snow)
    put(group,top=7)
    space(6)
}

internal fun BrowserActivity.protection() {
    val tab = current
    val site = Urls.host(if (tab.pending) tab.source else tab.url)
    val forSite = !tab.home && site.isNotEmpty() && !tab.pending
    val secret = tab.privateMode
    val listCount = FilterList.entries.count { Filters.status(it)?.failed == true }
    val state = when {
        !Filters.initialized -> "Preparando las reglas locales"
        Filters.updating -> "Buscando actualizaciones…"
        !Filters.loaded -> "Faltan reglas. Toca para reintentar."
        listCount>0 -> "Hay actualizaciones pendientes"
        else -> "EasyList, EasyList Spanish y EasyPrivacy"
    }
    sheet(if (forSite) "Protección del sitio" else if (secret) "Protección privada" else "Protección") {
        if (tab.pending && !tab.home) option(Symbol.CLOSE,stopLabel(),tint=accent) { stopPending() }
        if (forSite) {
            paragraph(site,snow)
            val mask = profiles.policy(site,secret)
            fun change(bit: Int) {
                if (tab !== current || tab.pending || site != Urls.host(tab.url)) return
                profiles.setPolicy(site,secret,mask xor bit)
                dismiss()
                engine.reload(tab)
            }
            option(Symbol.SHIELD,"Bloquear anuncios","EasyList y EasyList Spanish",status=mask and Protection.ADS != 0) {
                change(Protection.ADS)
            }
            option(Symbol.PRIVATE,"Bloquear rastreadores","EasyPrivacy",tint=purple,status=mask and Protection.TRACKERS != 0) {
                change(Protection.TRACKERS)
            }
            paragraph(if (secret) "Los cambios duran hasta cerrar la sesión privada. El silencio sigue activo."
                else "Solo afecta a este dominio. El silencio y la protección contra ventanas automáticas siguen activos.")
            rule()
            breakdown(tab.pageCounts,secret)
            if (tab.rejectedHosts.isNotEmpty()) option(Symbol.INFO,"Dominios bloqueados",
                "Solicitudes de esta página",arrow=true) { blockedSites(tab) }
            else paragraph("Recuento de esta página")
        } else {
            val counts = if (secret) profiles.privateCounts else Statistics.normal
            breakdown(counts,secret)
            paragraph(if (secret) "Totales de esta sesión. Se descartan al cerrar la última pestaña privada."
                else "Totales de la navegación normal en este dispositivo.")
            option(Symbol.INFO,"Cómo se cuentan los bloqueos",
                "Solicitudes y tareas en segundo plano",arrow=true) { countDetails(secret) }
        }
        rule()
        silenceOption(this)
        option(Symbol.RELOAD,"Listas de filtros",state,arrow=true) { listPanel() }
        val exceptions = profiles.exceptions(secret)
        if (exceptions.isNotEmpty()) option(Symbol.SETTINGS,"Excepciones por sitio",
            "Dominios personalizados · ${exceptions.size}",arrow=true) { exceptionPanel(secret) }
        if (!forSite && !secret) option(Symbol.DELETE,"Reiniciar contadores",tint=coral) {
            confirm("Reiniciar contadores","Se borrarán los totales de la navegación normal. Las reglas y las excepciones se conservarán.","Reiniciar",true) {
                Statistics.reset()
                updateChrome()
            }
        }
    }
    observeFilterPanel { protection() }
}

private fun BrowserActivity.countDetails(secret:Boolean) {
    val counts = if (secret) profiles.privateCounts else Statistics.normal
    sheet("Actividad de protección",{ protection() }) {
        breakdown(counts,secret)
        put(label("",14,snow,650,2).apply {
            pad(3,5,3,9)
            observeStats { "Solicitudes bloqueadas · ${formatted(counts.requests)}" }
        })
        if (counts.legacy>0)
            paragraph("Se incluyen ${formatted(counts.legacy)} solicitudes de la versión anterior sin clasificación.")
        put(label("",14,sub,520,0).apply {
            pad(3,5,3,9)
            observeStats {
                "En segundo plano · ${formatted(counts.workers)}\nAnuncios · ${formatted(counts.backgroundAds)}    Rastreadores · ${formatted(counts.backgroundTrackers)}"
            }
        })
        paragraph("Las tareas web de fondo se incluyen una vez en los totales, sin asignarlas a una página. Cuando coinciden las dos listas, la solicitud se cuenta como rastreo.")
        paragraph("Las ventanas rechazadas se cuentan aparte. Los elementos que solo se ocultan con estilos no suman solicitudes.")
        put(action("Volver") { protection() },top=12)
    }
}

private fun BrowserActivity.exceptionPanel(secret:Boolean) {
    val all = profiles.exceptions(secret).sorted()
    sheet("Excepciones por sitio",{ protection() }) {
        paragraph(if (secret) "Cambios temporales de la sesión privada." else "Cambios guardados en la navegación normal.")
        all.forEach { host ->
            val label = when (profiles.policy(host,secret)) {
                Protection.ADS -> "Se permite el rastreo"
                Protection.TRACKERS -> "Se permiten los anuncios"
                else -> "Ambos filtros en pausa"
            }
            option(Symbol.SHIELD,host,label,arrow=true) {
                confirm("Restaurar protección","Se bloquearán anuncios y rastreadores en $host.","Restaurar") {
                    profiles.setPolicy(host,secret,Protection.ALL)
                    if (!current.home && current.privateMode==secret && Urls.host(current.url)==host) engine.reload(current)
                    else protection()
                }
            }
        }
    }
}

internal fun BrowserActivity.listPanel() {
    sheet("Listas de filtros",{ protection() }) {
        paragraph("Cada lista se actualiza por separado. Si una falla, Bruma conserva su última copia válida.")
        FilterList.entries.forEach { list ->
            val status = Filters.status(list)
            val whenDue = if (list.days==1) "Cada día" else "Cada ${list.days} días"
            val info = when {
                status == null -> "Sin reglas locales"
                status.failed -> "Falló la revisión · Se conserva ${date(FilterList.versionTime(status.version))}"
                status.checked>0L -> "Comprobada el ${date(status.checked)}"
                else -> "Incluida el ${date(FilterList.versionTime(status.version))}"
            }
            option(Symbol.SHIELD,list.title,"$info\n$whenDue",if(status?.failed==true) coral else snow,arrow=true) {
                sheet(list.title,{ listPanel() }) {
                    val type = if (list==FilterList.PRIVACY) "Rastreadores" else "Anuncios"
                    paragraph("$type · $whenDue",if(list==FilterList.PRIVACY) purple else accent)
                    if (status!=null) paragraph("Versión publicada · ${status.version}")
                    paragraph(info)
                    paragraph("Origen · ${Urls.host(list.url)}")
                    put(action(if (Filters.updating(list)) "Actualizando…" else "Actualizar esta lista") { requestLists(listOf(list)) },top=12)
                }
            }
        }
        rule()
        option(Symbol.CLOCK,"Actualizaciones automáticas","Al abrir o volver a Bruma",status=store.autoUpdate) {
            store.autoUpdate = !store.autoUpdate
            if (store.autoUpdate) Filters.checkDue()
            listPanel()
        }
        put(action(if (Filters.updating) "Actualizando…" else "Actualizar todas") {
            requestLists(FilterList.entries)
        },top=12)
    }
    observeFilterPanel { listPanel() }
}

private fun BrowserActivity.requestLists(sources: List<FilterList>) {
    if (sources.all { Filters.updating(it) } || !Filters.initialized) { hint("Hay una actualización en curso"); return }
    val owner = WeakReference(this)
    val original = WeakReference(current)
    Filters.refresh(sources) { result ->
        val host = owner.get()?.takeUnless { it.isDestroyed || it.isFinishing } ?: return@refresh
        with(host) {
            if (current===original.get() && current.error==PageError.RULES && Filters.loaded && !wiping)
                engine.reload(current)
            when {
                result.failed.isEmpty() -> hint(if(sources.size==1) "Lista al día" else "Las tres listas están al día")
                else -> hint("No se pudo actualizar " + result.failed.joinToString { it.title })
            }
        }
    }
    listPanel()
}
