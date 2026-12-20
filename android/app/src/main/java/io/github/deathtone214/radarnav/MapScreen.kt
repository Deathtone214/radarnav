package io.github.deathtone214.radarnav

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.graphics.drawable.IconCompat

class MapScreen(car: CarContext, private val s: RadarSession) : Screen(car) {
    private var lastInvalidate = 0L

    private fun icon(res: Int) = CarIcon.Builder(IconCompat.createWithResource(carContext, res)).build()

    fun refresh(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (force || now - lastInvalidate > 1000) {
            lastInvalidate = now
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val nav = s.nav
        val r = s.renderer
        val strip = ActionStrip.Builder()
        if (nav.navigating) {
            strip.addAction(Action.Builder().setTitle("Stop").setIcon(icon(R.drawable.ic_close)).setOnClickListener { nav.stop() }.build())
        } else {
            strip.addAction(Action.Builder().setTitle("Where to?").setIcon(icon(R.drawable.ic_search))
                .setOnClickListener { screenManager.push(SearchScreen(carContext, s)) }.build())
        }
        strip.addAction(Action.Builder().setTitle(if (r.showRadar) "Radar on" else "Radar off").setIcon(icon(R.drawable.ic_radar))
            .setOnClickListener {
                r.showRadar = !r.showRadar
                carContext.getSharedPreferences("radarnav", 0).edit().putBoolean("radar", r.showRadar).apply()
                refresh(force = true)
            }.build())
        val n = s.alerts.size
        strip.addAction(Action.Builder().setTitle(if (n > 0) "Alerts ($n)" else "Alerts").setIcon(icon(R.drawable.ic_warning))
            .setOnClickListener { screenManager.push(AlertsScreen(carContext, s)) }.build())

        val mapStrip = ActionStrip.Builder()
        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_2) mapStrip.addAction(Action.PAN)
        mapStrip.addAction(Action.Builder().setIcon(icon(R.drawable.ic_zoom_in)).setOnClickListener { r.zoom += 1 }.build())
        mapStrip.addAction(Action.Builder().setIcon(icon(R.drawable.ic_zoom_out)).setOnClickListener { r.zoom -= 1 }.build())
        mapStrip.addAction(Action.Builder().setIcon(icon(R.drawable.ic_recenter)).setOnClickListener {
            if (r.follow) r.headingUp = !r.headingUp
            r.follow = true
            s.toast(if (r.headingUp) "Heading up" else "North up")
        }.build())

        val b = NavigationTemplate.Builder()
            .setActionStrip(strip.build())
            .setMapActionStrip(mapStrip.build())
            .setBackgroundColor(CarColor.createCustom(0xFF0B1E3A.toInt(), 0xFF0B1E3A.toInt()))

        val route = nav.route
        if (nav.loading) {
            b.setNavigationInfo(RoutingInfo.Builder().setLoading(true).build())
        } else if (nav.navigating && route != null && route.steps.isNotEmpty()) {
            val ri = RoutingInfo.Builder().setCurrentStep(nav.step(nav.stepIdx), Nav.distance(nav.distanceToNext()))
            if (nav.stepIdx + 1 < route.steps.size) ri.setNextStep(nav.step(nav.stepIdx + 1))
            b.setNavigationInfo(ri.build())
            b.setDestinationTravelEstimate(nav.estimate())
        }
        return b.build()
    }
}
