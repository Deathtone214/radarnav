package io.github.deathtone214.radarnav

import androidx.car.app.model.CarText
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import java.util.TimeZone
import kotlin.concurrent.thread

/** Turn-by-turn state: follows the route, speaks prompts, reroutes. */
class Nav(private val s: RadarSession) {
    var route: Route? = null
    var navigating = false
    var loading = false
    var stepIdx = 1          // index of the upcoming maneuver
    var along = 0.0          // meters travelled along the route
    private var nearIdx = 0
    private var offCount = 0
    private var lastReroute = 0L
    private val said = HashSet<String>()

    private val navMgr get() = s.carContext.getCarService(NavigationManager::class.java)

    fun start(place: Place) {
        val from = s.me
        if (from == null) { s.toast("Waiting for GPS…"); return }
        Recents.add(s.carContext, place)
        loading = true
        s.mapScreen?.refresh(force = true)
        fetch(from, place, reroute = false)
    }

    private fun fetch(from: LatLng, place: Place, reroute: Boolean) {
        thread {
            val r = try { Routing.osrm(from, place) } catch (e: Exception) { null }
            s.main.post {
                loading = false
                if (r == null) {
                    s.toast("Couldn't get a route. Check your connection.")
                    s.mapScreen?.refresh(force = true)
                    return@post
                }
                val wasNav = navigating
                route = r; navigating = true; stepIdx = minOf(1, r.steps.size - 1); along = 0.0; nearIdx = 0; offCount = 0
                said.clear()
                s.renderer.route = r.pts; s.renderer.dest = place.pos; s.renderer.navigating = true
                s.renderer.follow = true; s.renderer.zoom = 16.0
                if (!wasNav) {
                    try { navMgr.navigationStarted() } catch (e: Exception) { }
                    NavService.start(s.carContext, place.name)
                }
                val first = r.steps.getOrNull(0)?.text ?: ""
                if (reroute) s.speech.say("Rerouting.", flush = true)
                else s.speech.say("Starting route to ${place.name}. ${Geo.spoken(r.distance)}, about ${mins(r.duration)}. $first", flush = true)
                s.maybeCheckAlerts(force = true)
                s.mapScreen?.refresh(force = true)
            }
        }
    }

    fun stop(spoken: Boolean = true) {
        if (!navigating && route == null) return
        navigating = false; route = null; loading = false
        s.renderer.route = null; s.renderer.dest = null; s.renderer.navigating = false; s.renderer.requestDraw()
        try { navMgr.navigationEnded() } catch (e: Exception) { }
        NavService.stop(s.carContext)
        if (spoken) s.speech.say("Navigation ended.", flush = true)
        s.mapScreen?.refresh(force = true)
    }

    fun onLocation(p: LatLng, accuracy: Float) {
        val r = route ?: return
        if (!navigating || r.pts.size < 2) return
        // snap to the route near where we were
        var best = Double.MAX_VALUE; var bi = nearIdx; var bt = 0.0
        val from = maxOf(0, nearIdx - 10); val to = minOf(r.pts.size - 2, nearIdx + 300)
        for (i in from..to) {
            val (d, t) = Geo.project(p, r.pts[i], r.pts[i + 1])
            if (d < best) { best = d; bi = i; bt = t }
        }
        if (best > 60 && accuracy < 40) {
            offCount++
            if (offCount >= 3 && System.currentTimeMillis() - lastReroute > 15_000) {
                lastReroute = System.currentTimeMillis()
                offCount = 0
                fetch(p, r.dest, reroute = true)
            }
            return
        }
        offCount = 0
        nearIdx = bi
        along = r.cum[bi] + bt * (r.cum[bi + 1] - r.cum[bi])

        while (stepIdx < r.steps.size - 1 && along > r.stepAlong[stepIdx] - 8) stepIdx++
        val remaining = r.total - along
        if (remaining < 30 || (stepIdx == r.steps.size - 1 && r.stepAlong[stepIdx] - along < 25)) {
            s.speech.say("You have arrived at ${r.dest.name}.", flush = true)
            stop(spoken = false)
            return
        }
        val step = r.steps[stepIdx]
        val dist = r.stepAlong[stepIdx] - along
        val farAt = if ((r.steps.getOrNull(stepIdx - 1)?.distance ?: 0.0) > 3000) 1600.0 else 400.0
        if (dist < farAt && dist > 120 && said.add("$stepIdx-far")) s.speech.say("In ${Geo.spoken(dist)}, ${step.text}", flush = true)
        if (dist <= 70 && said.add("$stepIdx-near")) { said.add("$stepIdx-far"); s.speech.say(step.text, flush = true) }
        try { navMgr.updateTrip(trip()) } catch (e: Exception) { }
    }

    fun distanceToNext(): Double {
        val r = route ?: return 0.0
        return (r.stepAlong[stepIdx] - along).coerceAtLeast(0.0)
    }

    fun estimate(): TravelEstimate {
        val r = route!!
        val remaining = (r.total - along).coerceAtLeast(0.0)
        val secs = if (r.total > 0) (r.duration * remaining / r.total).toLong() else 0L
        return TravelEstimate.Builder(distance(remaining), DateTimeWithZone.create(System.currentTimeMillis() + secs * 1000, TimeZone.getDefault()))
            .setRemainingTimeSeconds(secs)
            .build()
    }

    fun step(i: Int): Step {
        val st = route!!.steps[i]
        val b = Step.Builder(CarText.create(st.text)).setManeuver(TurnIcons.maneuver(st))
        if (st.name.isNotBlank()) b.setRoad(st.name)
        return b.build()
    }

    private fun trip(): Trip {
        val r = route!!
        val est = estimate()
        val stepEst = TravelEstimate.Builder(distance(distanceToNext()), DateTimeWithZone.create(System.currentTimeMillis(), TimeZone.getDefault())).build()
        return Trip.Builder()
            .addStep(step(stepIdx), stepEst)
            .addDestination(Destination.Builder().setName(r.dest.name).setAddress(r.dest.detail.ifBlank { " " }).build(), est)
            .setLoading(false)
            .build()
    }

    companion object {
        fun distance(m: Double): Distance {
            val mi = m / 1609.344
            return when {
                mi < 0.1 -> Distance.create(((m * 3.28084) / 50).toInt() * 50.0, Distance.UNIT_FEET)
                mi < 10 -> Distance.create(mi, Distance.UNIT_MILES_P1)
                else -> Distance.create(mi, Distance.UNIT_MILES)
            }
        }

        fun mins(sec: Double): String {
            val m = (sec / 60).toInt()
            return if (m < 60) "$m minutes" else "${m / 60} hours ${m % 60} minutes"
        }
    }
}
