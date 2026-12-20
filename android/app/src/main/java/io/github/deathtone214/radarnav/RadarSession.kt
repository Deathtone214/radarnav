package io.github.deathtone214.radarnav

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.car.app.AppManager
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.concurrent.thread

class RadarSession : Session(), DefaultLifecycleObserver {
    lateinit var renderer: MapRenderer
    lateinit var speech: Speech
    lateinit var nav: Nav
    val main = Handler(Looper.getMainLooper())

    var me: LatLng? = null
    var mapScreen: MapScreen? = null

    // weather alerts
    var alerts: List<WxAlert> = emptyList()
    var alertsLoading = false
    private val heard = HashSet<String>()
    private var lastAlertCheck = 0L
    private var lastAlertPos: LatLng? = null
    val autoRead: Boolean
        get() = carContext.getSharedPreferences("radarnav", 0).getBoolean("autoRead", true)

    private var locating = false
    private val listener = LocationListener { onLocation(it) }

    override fun onCreateScreen(intent: Intent): Screen {
        renderer = MapRenderer(carContext)
        speech = Speech(carContext)
        nav = Nav(this)
        renderer.showRadar = carContext.getSharedPreferences("radarnav", 0).getBoolean("radar", true)
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(renderer)
        carContext.getCarService(NavigationManager::class.java).setNavigationManagerCallback(object : NavigationManagerCallback {
            override fun onStopNavigation() { nav.stop(spoken = false) }
            override fun onAutoDriveEnabled() { }
        })
        lifecycle.addObserver(this)

        val map = MapScreen(carContext, this)
        mapScreen = map
        if (!hasLocationPermission()) {
            carContext.getCarService(ScreenManager::class.java).push(map)
            return PermissionScreen(carContext, this)
        }
        startLocation()
        return map
    }

    fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(carContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun startLocation() {
        if (locating || !hasLocationPermission()) return
        val lm = carContext.getSystemService(LocationManager::class.java) ?: return
        try {
            val last = listOfNotNull(
                lm.getLastKnownLocation(LocationManager.GPS_PROVIDER),
                lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER),
            ).maxByOrNull { it.time }
            last?.let { onLocation(it) }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER))
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 0f, listener, Looper.getMainLooper())
            locating = true
        } catch (e: SecurityException) {
            toast("RadarNav needs location permission")
        }
    }

    private fun stopLocation() {
        if (!locating) return
        carContext.getSystemService(LocationManager::class.java)?.removeUpdates(listener)
        locating = false
    }

    private var lastGps = 0L

    private fun onLocation(l: Location) {
        val now = System.currentTimeMillis()
        if (l.provider == LocationManager.GPS_PROVIDER) lastGps = now
        else if (now - lastGps < 10_000) return // prefer GPS when we have it
        val p = LatLng(l.latitude, l.longitude)
        val prev = me
        me = p
        if (l.hasBearing() && l.speed > 1.5f) renderer.heading = l.bearing
        else if (prev != null && Geo.dist(prev, p) > 8) renderer.heading = Geo.bearing(prev, p).toFloat()
        renderer.me = p
        renderer.requestDraw()
        nav.onLocation(p, l.accuracy)
        maybeCheckAlerts()
        mapScreen?.refresh()
    }

    fun maybeCheckAlerts(force: Boolean = false) {
        val p = me ?: return
        val now = System.currentTimeMillis()
        val moved = lastAlertPos?.let { Geo.dist(it, p) } ?: Double.MAX_VALUE
        if (!force && (alertsLoading || (now - lastAlertCheck < 300_000 && moved < 5000))) return
        alertsLoading = true
        lastAlertCheck = now; lastAlertPos = p
        val r = nav.route; val along = nav.along
        thread {
            val list = try { Nws.forTrip(p, r, along) } catch (e: Exception) { null }
            main.post {
                alertsLoading = false
                if (list != null) {
                    alerts = list
                    val fresh = list.filter { heard.add(it.id) }
                    if (fresh.isNotEmpty()) {
                        val a = fresh.first()
                        toast("⚠ ${a.event}${if (a.onRoute) " on your route" else ""}")
                        if (autoRead) fresh.take(3).forEach { speech.say(alertSpeech(it)) }
                    }
                    mapScreen?.refresh(force = true)
                }
            }
        }
    }

    fun alertSpeech(a: WxAlert): String =
        "Weather alert${if (a.onRoute) " on your route" else ""}: ${a.event}. " +
            a.headline.replace(Regex("\\bby NWS\\b.*$"), "").trim()

    fun toast(msg: String) {
        try { CarToast.makeText(carContext, msg, CarToast.LENGTH_LONG).show() } catch (e: Exception) { }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        nav.stop(spoken = false)
        stopLocation()
        speech.shutdown()
        renderer.shutdown()
    }
}
