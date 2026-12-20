package io.github.deathtone214.radarnav

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import kotlin.concurrent.thread

class SearchScreen(car: CarContext, private val s: RadarSession) : Screen(car) {
    private var query = ""
    private var results: List<Place> = Recents.load(car)
    private var showingRecents = true
    private var loading = false
    private var seq = 0
    private val pendingSearch = Runnable { run(query, full = false) }

    private fun icon(res: Int) = CarIcon.Builder(IconCompat.createWithResource(carContext, res)).build()

    private fun run(q: String, full: Boolean) {
        if (q.isBlank()) {
            results = Recents.load(carContext); showingRecents = true; loading = false; invalidate(); return
        }
        val my = ++seq
        loading = true
        invalidate()
        val near = s.me
        thread {
            val list = try {
                if (full) Search.nominatim(q, near).ifEmpty { Search.photon(q, near) }
                else try { Search.photon(q, near) } catch (e: Exception) { Search.nominatim(q, near) }
            } catch (e: Exception) { null }
            s.main.post {
                if (my != seq) return@post
                loading = false
                showingRecents = false
                results = list ?: emptyList()
                if (list == null) s.toast("Search failed. Check your connection.")
                invalidate()
            }
        }
    }

    override fun onGetTemplate(): Template {
        val b = SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchTextChanged(text: String) {
                query = text
                s.main.removeCallbacks(pendingSearch)
                s.main.postDelayed(pendingSearch, 500)
            }

            override fun onSearchSubmitted(text: String) {
                query = text
                s.main.removeCallbacks(pendingSearch)
                run(text, full = true)
            }
        })
            .setHeaderAction(Action.BACK)
            .setSearchHint("Address or place")
            .setInitialSearchText(query)
            .setShowKeyboardByDefault(results.isEmpty() && query.isBlank())

        if (loading) return b.setLoading(true).build()

        val list = ItemList.Builder()
        val me = s.me
        results.take(6).forEach { p ->
            val dist = if (me != null) Geo.short(Geo.dist(me, p.pos)) else ""
            val sub = listOf(p.detail, dist).filter { it.isNotBlank() }.joinToString(" · ")
            val row = Row.Builder().setTitle(p.name)
                .setImage(icon(if (showingRecents) R.drawable.ic_history else R.drawable.ic_place))
                .setOnClickListener {
                    s.nav.start(p)
                    screenManager.popToRoot()
                }
            if (sub.isNotBlank()) row.addText(sub)
            list.addItem(row.build())
        }
        list.setNoItemsMessage(if (query.isBlank()) "Type an address or place" else "No results. Press search for a full address lookup.")
        return b.setItemList(list.build()).build()
    }
}
