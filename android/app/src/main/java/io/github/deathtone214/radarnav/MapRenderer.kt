package io.github.deathtone214.radarnav

import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.*

/** Draws OpenStreetMap tiles, NEXRAD radar, the route and the car onto the Android Auto screen. */
class MapRenderer(private val car: CarContext) : SurfaceCallback {
    private var container: SurfaceContainer? = null
    private var visible: Rect? = null

    var zoom = 15.0
        set(v) { field = v.coerceIn(4.0, 18.0); requestDraw() }
    var follow = true
        set(v) { field = v; requestDraw() }
    var center = LatLng(41.8781, -87.6298)
    var me: LatLng? = null
    var heading = 0f
    var headingUp = true
    var navigating = false
    var route: List<LatLng>? = null
    var dest: LatLng? = null
    var showRadar = true
        set(v) { field = v; requestDraw() }

    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(4)
    private val pending: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val failed = HashMap<String, Long>()
    private val cache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private var drawPosted = false

    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val darkPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        val inv = ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f))
        // hue rotate 180 so water stays blue after inverting
        val hue = ColorMatrix(floatArrayOf(
            -0.574f, 1.43f, 0.144f, 0f, 0f,
            0.426f, 0.43f, 0.144f, 0f, 0f,
            0.426f, 1.43f, -0.856f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f))
        inv.postConcat(hue)
        inv.postConcat(ColorMatrix().apply { setScale(0.85f, 0.85f, 0.9f, 1f) })
        colorFilter = ColorMatrixColorFilter(inv)
    }
    private val radarPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 175 }
    private val routeOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.parseColor("#0D47A1"); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val routeInner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.parseColor("#2F8BFF"); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f; color = Color.DKGRAY }

    override fun onSurfaceAvailable(c: SurfaceContainer) { container = c; requestDraw() }
    override fun onVisibleAreaChanged(r: Rect) { visible = r; requestDraw() }
    override fun onStableAreaChanged(r: Rect) { requestDraw() }
    override fun onSurfaceDestroyed(c: SurfaceContainer) { container = null }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        // Pan: move the map center by the dragged pixels
        val zi = floor(zoom).toInt(); val sc = 2.0.pow(zoom - zi)
        val wx = Geo.worldX(center.lon, zi) + distanceX / sc
        val wy = Geo.worldY(center.lat, zi) + distanceY / sc
        follow = false
        center = LatLng(Geo.latFromY(wy, zi), Geo.lonFromX(wx, zi))
        requestDraw()
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        if (scaleFactor > 0) zoom += ln(scaleFactor.toDouble()) / ln(2.0)
    }

    fun requestDraw() {
        if (drawPosted) return
        drawPosted = true
        main.postDelayed({ drawPosted = false; draw() }, 16)
    }

    private fun draw() {
        val c = container ?: return
        val s = c.surface ?: return
        if (!s.isValid) return
        val canvas = try { s.lockCanvas(null) } catch (e: Exception) { return } ?: return
        try {
            render(canvas, c.width, c.height)
        } catch (e: Exception) {
            // never crash the car screen because of a drawing problem
        } finally {
            try { s.unlockCanvasAndPost(canvas) } catch (e: Exception) { }
        }
    }

    private fun radarBucket() = System.currentTimeMillis() / 300_000L

    private fun tile(layer: String, z: Int, x: Int, y: Int, bucket: Long): Bitmap? {
        val key = if (layer == "rad") "rad/$bucket/$z/$x/$y" else "$layer/$z/$x/$y"
        cache.get(key)?.let { return it }
        val now = System.currentTimeMillis()
        val f = failed[key]
        if (!pending.contains(key) && (f == null || now - f > 30_000) && pending.size < 48) {
            pending.add(key)
            val url = if (layer == "rad")
                "https://mesonet.agron.iastate.edu/cache/tile.py/1.0.0/nexrad-n0q-900913/$z/$x/$y.png?_=$bucket"
            else "https://tile.openstreetmap.org/$z/$x/$y.png"
            pool.execute {
                val bmp = Net.bitmap(url)
                main.post {
                    pending.remove(key)
                    if (bmp != null) cache.put(key, bmp) else failed[key] = System.currentTimeMillis()
                    requestDraw()
                }
            }
        }
        return null
    }

    private fun render(cv: Canvas, w: Int, h: Int) {
        val dark = car.isDarkMode
        cv.drawColor(if (dark) Color.rgb(28, 30, 34) else Color.rgb(236, 232, 224))
        val area = visible ?: Rect(0, 0, w, h)
        val mine = me
        if (follow && mine != null) center = mine
        val ctr = center
        val cx = area.exactCenterX()
        val cy = if (follow && navigating) area.top + area.height() * 0.70f else area.exactCenterY()

        val zi = floor(zoom).toInt()
        val sc = 2.0.pow(zoom - zi).toFloat()
        val wx = Geo.worldX(ctr.lon, zi); val wy = Geo.worldY(ctr.lat, zi)
        val rot = if (headingUp && follow && mine != null) -heading else 0f
        val n = 1 shl zi

        cv.save()
        cv.translate(cx, cy)
        cv.rotate(rot)
        cv.scale(sc, sc)

        val radius = hypot(w.toDouble(), h.toDouble()) / sc
        val tx0 = floor((wx - radius) / 256).toInt(); val tx1 = floor((wx + radius) / 256).toInt()
        val ty0 = max(0, floor((wy - radius) / 256).toInt()); val ty1 = min(n - 1, floor((wy + radius) / 256).toInt())
        val bucket = radarBucket()
        val dst = RectF()
        val src = Rect()
        for (layer in if (showRadar) listOf("osm", "rad") else listOf("osm")) {
            val p = when { layer == "rad" -> radarPaint; dark -> darkPaint; else -> tilePaint }
            for (ty in ty0..ty1) for (txr in tx0..tx1) {
                val tx = ((txr % n) + n) % n
                val left = (txr * 256 - wx).toFloat(); val top = (ty * 256 - wy).toFloat()
                dst.set(left, top, left + 256.5f, top + 256.5f)
                var bmp = tile(layer, zi, tx, ty, bucket)
                if (bmp == null && layer == "rad") bmp = cache.get("rad/${bucket - 1}/$zi/$tx/$ty")
                if (bmp != null) { cv.drawBitmap(bmp, null, dst, p); continue }
                // fall back to a scaled-up parent tile while this one loads
                for (up in 1..4) {
                    val pz = zi - up; if (pz < 0) break
                    val px = tx shr up; val py = ty shr up
                    val key = if (layer == "rad") "rad/$bucket/$pz/$px/$py" else "$layer/$pz/$px/$py"
                    val pb = cache.get(key) ?: continue
                    val part = 256 shr up
                    val ox = (tx - (px shl up)) * part; val oy = (ty - (py shl up)) * part
                    src.set(ox, oy, ox + part, oy + part)
                    cv.drawBitmap(pb, src, dst, p)
                    break
                }
            }
        }

        // route line
        route?.let { pts ->
            if (pts.size > 1) {
                val path = Path()
                pts.forEachIndexed { i, q ->
                    val x = (Geo.worldX(q.lon, zi) - wx).toFloat(); val y = (Geo.worldY(q.lat, zi) - wy).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                routeOuter.strokeWidth = 14f / sc; routeInner.strokeWidth = 9f / sc
                cv.drawPath(path, routeOuter); cv.drawPath(path, routeInner)
            }
        }
        dest?.let { d ->
            val x = (Geo.worldX(d.lon, zi) - wx).toFloat(); val y = (Geo.worldY(d.lat, zi) - wy).toFloat()
            cv.save(); cv.translate(x, y); cv.rotate(-rot); cv.scale(1 / sc, 1 / sc)
            val pin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E53935") }
            cv.drawCircle(0f, -22f, 14f, pin)
            cv.drawPath(Path().apply { moveTo(-11f, -14f); lineTo(0f, 6f); lineTo(11f, -14f); close() }, pin)
            cv.drawCircle(0f, -22f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            cv.restore()
        }
        // the car
        mine?.let { m ->
            val x = (Geo.worldX(m.lon, zi) - wx).toFloat(); val y = (Geo.worldY(m.lat, zi) - wy).toFloat()
            cv.save(); cv.translate(x, y); cv.scale(1 / sc, 1 / sc); cv.rotate(heading)
            val arrow = Path().apply { moveTo(0f, -26f); lineTo(18f, 18f); lineTo(0f, 8f); lineTo(-18f, 18f); close() }
            cv.drawCircle(0f, 0f, 30f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 47, 139, 255) })
            cv.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 6f; strokeJoin = Paint.Join.ROUND })
            cv.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2F8BFF") })
            cv.restore()
        }
        cv.restore()

        text.color = if (dark) Color.LTGRAY else Color.DKGRAY
        cv.drawText("© OpenStreetMap" + if (showRadar) " · Radar: NEXRAD/IEM" else "", area.left + 10f, area.bottom - 10f, text)
    }

    fun shutdown() {
        pool.shutdownNow()
        cache.evictAll()
    }
}
