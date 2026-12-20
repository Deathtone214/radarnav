package io.github.deathtone214.radarnav

import android.Manifest
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.ParkedOnlyOnClickListener
import androidx.car.app.model.Template

class PermissionScreen(car: CarContext, private val s: RadarSession) : Screen(car) {
    override fun onGetTemplate(): Template {
        val allow = Action.Builder().setTitle("Allow location")
            .setOnClickListener(ParkedOnlyOnClickListener.create {
                carContext.requestPermissions(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { granted, _ ->
                    if (granted.contains(Manifest.permission.ACCESS_FINE_LOCATION)) {
                        s.startLocation()
                        screenManager.pop()
                    } else {
                        s.toast("Open RadarNav on your phone to allow location")
                    }
                }
            }).build()
        return MessageTemplate.Builder("RadarNav needs your location to show the map, radar and directions. If nothing happens, open RadarNav on your phone and allow location there.")
            .setTitle("Location needed")
            .addAction(allow)
            .build()
    }
}
