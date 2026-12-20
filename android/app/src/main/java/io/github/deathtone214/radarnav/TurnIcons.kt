package io.github.deathtone214.radarnav

import android.graphics.*
import androidx.car.app.model.CarIcon
import androidx.car.app.navigation.model.Maneuver
import androidx.core.graphics.drawable.IconCompat
import kotlin.math.cos
import kotlin.math.sin

/** Draws turn arrows at run time and maps OSRM maneuvers to Android Auto maneuvers. */
object TurnIcons {
    private val cache = HashMap<String, CarIcon>()

    private fun paint(w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = w
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    private fun head(c: Canvas, x: Float, y: Float, angDeg: Double) {
        val a = Math.toRadians(angDeg)
        val p = Path()
        val len = 30f; val wid = 24f
        val tx = x + (sin(a) * len * 0.35).toFloat(); val ty = y - (cos(a) * len * 0.35).toFloat()
        val bx = x - (sin(a) * len * 0.65).toFloat(); val by = y + (cos(a) * len * 0.65).toFloat()
        p.moveTo(tx, ty)
        p.lineTo(bx + (cos(a) * wid).toFloat(), by + (sin(a) * wid).toFloat())
        p.lineTo(bx - (cos(a) * wid).toFloat(), by - (sin(a) * wid).toFloat())
        p.close()
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL })
    }

    /** angle: 0 straight, +right, -left (degrees). */
    private fun arrow(angle: Double): Bitmap {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val pt = paint(14f)
        val sx = 64f - (angle / 180.0 * 24).toFloat()
        val path = Path().apply { moveTo(sx, 120f); lineTo(sx, 66f) }
        val a = Math.toRadians(angle)
        val l = 46.0
        val ex = sx + (sin(a) * l).toFloat(); val ey = 66f - (cos(a) * l).toFloat()
        path.lineTo(ex, ey)
        c.drawPath(path, pt)
        head(c, ex + (sin(a) * 10).toFloat(), ey - (cos(a) * 10).toFloat(), angle)
        return bmp
    }

    private fun uturn(): Bitmap {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val pt = paint(14f)
        val p = Path().apply { moveTo(84f, 120f); lineTo(84f, 52f); arcTo(RectF(44f, 12f, 84f, 52f), 0f, -180f); lineTo(44f, 80f) }
        c.drawPath(p, pt); head(c, 44f, 92f, 180.0)
        return bmp
    }

    private fun roundabout(): Bitmap {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val pt = paint(12f)
        c.drawCircle(64f, 58f, 24f, pt)
        c.drawLine(64f, 122f, 64f, 82f, pt)
        c.drawLine(82f, 40f, 104f, 18f, pt)
        head(c, 108f, 14f, 45.0)
        return bmp
    }

    private fun flag(): Bitmap {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val f = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val p = Path().apply {
            moveTo(64f, 120f); cubicTo(64f, 90f, 30f, 70f, 30f, 44f)
            arcTo(RectF(30f, 10f, 98f, 78f), 180f, 180f); cubicTo(98f, 70f, 64f, 90f, 64f, 120f); close()
        }
        c.drawPath(p, f)
        c.drawCircle(64f, 44f, 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        return bmp
    }

    private fun icon(key: String, make: () -> Bitmap): CarIcon =
        cache.getOrPut(key) { CarIcon.Builder(IconCompat.createWithBitmap(make())).build() }

    private fun angleOf(mod: String?): Double = when (mod) {
        "sharp right" -> 135.0; "right" -> 90.0; "slight right" -> 40.0
        "sharp left" -> -135.0; "left" -> -90.0; "slight left" -> -40.0
        else -> 0.0
    }

    fun maneuver(s: RStep): Maneuver {
        val right = s.modifier?.contains("right") == true
        val left = s.modifier?.contains("left") == true
        val type: Int
        val ic: CarIcon
        when (s.type) {
            "arrive" -> {
                type = if (right) Maneuver.TYPE_DESTINATION_RIGHT else if (left) Maneuver.TYPE_DESTINATION_LEFT else Maneuver.TYPE_DESTINATION
                ic = icon("flag") { flag() }
            }
            "depart" -> { type = Maneuver.TYPE_DEPART; ic = icon("a0") { arrow(0.0) } }
            "roundabout", "rotary" -> {
                ic = icon("rb") { roundabout() }
                val b = Maneuver.Builder(if (s.exit != null) Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW else Maneuver.TYPE_ROUNDABOUT_ENTER_CCW).setIcon(ic)
                if (s.exit != null) b.setRoundaboutExitNumber(s.exit.coerceAtLeast(1))
                return b.build()
            }
            "exit roundabout", "exit rotary" -> { type = Maneuver.TYPE_ROUNDABOUT_EXIT_CCW; ic = icon("rb") { roundabout() } }
            else -> {
                if (s.modifier == "uturn") {
                    type = Maneuver.TYPE_U_TURN_LEFT; ic = icon("u") { uturn() }
                } else {
                    val ang = angleOf(s.modifier)
                    ic = icon("a$ang") { arrow(ang) }
                    type = when (s.type) {
                        "fork" -> if (right) Maneuver.TYPE_FORK_RIGHT else Maneuver.TYPE_FORK_LEFT
                        "merge" -> if (right) Maneuver.TYPE_MERGE_RIGHT else if (left) Maneuver.TYPE_MERGE_LEFT else Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED
                        "on ramp" -> if (left) Maneuver.TYPE_ON_RAMP_NORMAL_LEFT else Maneuver.TYPE_ON_RAMP_NORMAL_RIGHT
                        "off ramp" -> if (left) Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT else Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT
                        else -> when (s.modifier) {
                            "sharp right" -> Maneuver.TYPE_TURN_SHARP_RIGHT
                            "right" -> Maneuver.TYPE_TURN_NORMAL_RIGHT
                            "slight right" -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
                            "sharp left" -> Maneuver.TYPE_TURN_SHARP_LEFT
                            "left" -> Maneuver.TYPE_TURN_NORMAL_LEFT
                            "slight left" -> Maneuver.TYPE_TURN_SLIGHT_LEFT
                            else -> Maneuver.TYPE_STRAIGHT
                        }
                    }
                }
            }
        }
        return Maneuver.Builder(type).setIcon(ic).build()
    }
}
