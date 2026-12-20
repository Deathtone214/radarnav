package io.github.deathtone214.radarnav

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template

class AlertsScreen(car: CarContext, private val s: RadarSession) : Screen(car) {
    override fun onGetTemplate(): Template {
        val b = ListTemplate.Builder().setTitle("Weather alerts").setHeaderAction(Action.BACK)
        if (s.alertsLoading && s.alerts.isEmpty()) return b.setLoading(true).build()

        val list = ItemList.Builder()
        val auto = s.autoRead
        list.addItem(Row.Builder().setTitle(if (auto) "Read new alerts aloud: On" else "Read new alerts aloud: Off")
            .addText("Tap to turn ${if (auto) "off" else "on"}")
            .setOnClickListener {
                carContext.getSharedPreferences("radarnav", 0).edit().putBoolean("autoRead", !auto).apply()
                if (auto) s.speech.stop()
                invalidate()
            }.build())
        if (s.alerts.isNotEmpty()) {
            list.addItem(Row.Builder().setTitle("Read all aloud").setOnClickListener {
                s.speech.stop()
                s.alerts.forEach { s.speech.say(s.alertSpeech(it)) }
            }.build())
        }
        s.alerts.take(4).forEach { a ->
            list.addItem(Row.Builder()
                .setTitle((if (a.onRoute) "On route: " else "") + a.event)
                .addText(a.headline.ifBlank { a.area }.take(120))
                .setOnClickListener {
                    s.speech.say(s.alertSpeech(a) + " " + a.instruction.take(400), flush = true)
                }.build())
        }
        if (s.alerts.isEmpty()) {
            list.addItem(Row.Builder().setTitle("No active alerts").addText("National Weather Service, here and along your route").build())
        }
        return b.setSingleList(list.build()).build()
    }
}
