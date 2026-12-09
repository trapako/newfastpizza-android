package ru.newfastpizza.android

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Locale
import org.json.JSONObject

internal data class GeoPoint(val latitude: Double, val longitude: Double) {
    fun body() = json("latitude" to latitude, "longitude" to longitude)
    fun label(): String = String.format(Locale.ROOT, "%.5f, %.5f", latitude, longitude)

    companion object {
        fun from(value: JSONObject?): GeoPoint? = validated(value.number("latitude"), value.number("longitude"))
        private fun validated(latitude: Double?, longitude: Double?): GeoPoint? =
            if (latitude != null && longitude != null && latitude in -90.0..90.0 && longitude in -180.0..180.0) {
                GeoPoint(latitude, longitude)
            } else null
    }
}

@Composable
internal fun DeliveryMap(
    destination: GeoPoint,
    position: GeoPoint? = null,
    route: List<GeoPoint> = emptyList(),
    positionLabel: String = "Позиция курьера",
    navigate: Boolean = false,
    onSelect: ((GeoPoint) -> Unit)? = null
) {
    EmbeddedDeliveryMap(destination, position, route, onSelect)
    if (onSelect == null) {
        Text("Точка доставки · " + destination.label())
        if (position != null) Text(positionLabel + " · " + position.label())
    }
    val context = LocalContext.current
    var error by remember { mutableStateOf(false) }
    TextButton(onClick = {
        val maps = Uri.parse("https://yandex.ru/maps/").buildUpon()
        if (navigate) {
            val from = position?.let { it.latitude.toString() + "," + it.longitude }.orEmpty()
            maps.appendQueryParameter("mode", "routes")
            maps.appendQueryParameter("rtext", from + "~" + destination.latitude + "," + destination.longitude)
        } else {
            val points = listOfNotNull(destination, position).joinToString("~") { point ->
                point.longitude.toString() + "," + point.latitude
            }
            maps.appendQueryParameter("pt", points)
            maps.appendQueryParameter("z", "14")
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, maps.build()))
            error = false
        } catch (_: ActivityNotFoundException) {
            error = true
        }
    }) { Text(if (navigate) "Маршрут в Яндекс Картах" else "Открыть Яндекс Карты") }
    if (error) Text("На устройстве нет приложения для открытия карты.")
}
