package ru.newfastpizza.android

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import org.json.JSONObject

@Composable
internal fun DriverScreen(gateway: Gateway, operation: Operation, foreground: Boolean) {
    var profile by remember { mutableStateOf<JSONObject?>(null) }
    var delivery by remember { mutableStateOf<JSONObject?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var pollError by remember { mutableStateOf<String?>(null) }
    var locationError by remember { mutableStateOf<String?>(null) }
    var hasSent by remember { mutableStateOf(false) }
    var blocked by remember { mutableStateOf(false) }
    var completeId by remember { mutableStateOf<String?>(null) }
    val location = rememberDeviceLocation(foreground && !blocked)
    val latestLocation by rememberUpdatedState(location.point)

    LaunchedEffect(foreground, operation.busy) {
        if (!foreground || operation.busy) return@LaunchedEffect
        while (true) {
            try {
                delivery = gateway.data("/driver/deliveries/current")
                loaded = true
                pollError = null
                blocked = false
                profile = gateway.data("/driver/me")
            } catch (failure: Exception) {
                pollError = operation.explain(failure)
                if (failure is ApiFailure && failure.status == 403) {
                    blocked = true
                    delivery = null
                }
            }
            delay(3_000)
        }
    }

    LaunchedEffect(foreground, blocked, location.point != null) {
        if (!foreground || blocked || latestLocation == null) {
            hasSent = false
            return@LaunchedEffect
        }
        while (true) {
            val position = latestLocation ?: break
            try {
                // Location pings omit status so delayed requests cannot overwrite a delivery transition.
                gateway.data("/driver/location", "POST", position.body())
                hasSent = true
                locationError = null
            } catch (failure: Exception) {
                locationError = operation.explain(failure)
                hasSent = false
            }
            delay(10_000)
        }
    }

    fun act(id: String, action: String) {
        operation.run {
            val updated = gateway.data("/driver/deliveries/" + id + "/" + action, "POST")
            delivery = if (action == "complete") null else updated
            if (action == "complete") operation.message = "Доставка завершена."
            if (action == "decline") operation.message = "Задание отклонено."
            profile = gateway.data("/driver/me")
        }
    }

    Screen {
        Text("Кабинет водителя", style = MaterialTheme.typography.headlineMedium)
        pollError?.let { Notice(it, true) }
        Panel {
            val name = listOf(profile.text("firstName"), profile.text("lastName")).filter(String::isNotBlank).joinToString(" ")
            if (name.isNotBlank()) Text(name, style = MaterialTheme.typography.titleLarge)
            val label = profile.text("statusLabel")
            if (label.isNotBlank()) Text("Статус · " + label)
            if (!blocked) {
                if (!location.permitted) {
                    Text("Разрешите геолокацию, чтобы получать задания и передавать позицию.")
                    OutlinedButton(onClick = location.request) { Text("Включить геолокацию") }
                } else {
                    Text(when {
                        location.point == null -> "Ожидаем свежую геопозицию. Проверьте, включена ли геолокация."
                        hasSent -> "Геопозиция передаётся, пока приложение открыто."
                        else -> "Отправляем геопозицию…"
                    })
                }
                locationError?.takeIf { location.point != null }?.let { Notice(it, true) }
                // Автоназначение выбирает только водителей с позицией в Redis (TTL 90 с): без геопозиции заказы не придут
                if (profile.text("status") == "FREE" && !hasSent) {
                    Notice("Вы «Свободен», но геопозиция не передаётся — новые заказы вам не назначаются. " +
                        "В эмуляторе задайте точку: Extended controls → Location → Set location.", true)
                }
                if (profile != null && loaded && delivery == null) {
                    StatusButton("Свободен", "FREE", profile, operation, gateway) { profile = it }
                    StatusButton("В филиале", "AT_BRANCH", profile, operation, gateway) { profile = it }
                    StatusButton("В пути", "ON_ROUTE", profile, operation, gateway) { profile = it }
                }
            }
        }
        if (!blocked && delivery == null && pollError == null) {
            Text(if (loaded) "Текущих заданий нет." else "Проверяем задания…")
        }
        val current = delivery
        if (!blocked && current != null) {
            val id = current.getString("id")
            val status = current.text("status")
            Panel {
                Text(
                    when (status) {
                        "ASSIGNED" -> "Новое задание"
                        "PREPARING" -> "Заказ принят"
                        "ON_THE_WAY" -> "Доставка в пути"
                        else -> "Текущая доставка"
                    },
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleLarge
                )
                val destination = GeoPoint.from(current)
                val route = current.objects("route").mapNotNull(GeoPoint::from)
                val address = current.text("addressText").ifBlank { destination?.label().orEmpty() }
                if (address.isNotBlank()) Text(address)
                val eta = current.text("etaMinutes")
                if (eta.isNotBlank()) Text("Ориентировочно " + eta + " мин.")
                val distance = current.text("distanceMeters")
                if (distance.isNotBlank()) Text("Расстояние " + distance + " м")
                Text("Сумма заказа " + rubles(current.text("totalAmount")))
                val phone = current.text("customerPhone")
                if (phone.isNotBlank()) {
                    val context = LocalContext.current
                    TextButton(onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null)))
                        } catch (_: ActivityNotFoundException) {
                            operation.error = "На устройстве нет приложения для звонков."
                        }
                    }) { Text("Позвонить " + phone) }
                }
                if (destination != null) {
                    DeliveryMap(destination, location.point, route, positionLabel = "Моя позиция", navigate = true)
                }
                when (status) {
                    "ASSIGNED" -> Row {
                        Button(enabled = !operation.busy, onClick = { act(id, "accept") }) { Text("Принять") }
                        TextButton(enabled = !operation.busy, onClick = { act(id, "decline") }) { Text("Отклонить") }
                    }
                    "PREPARING" -> Button(enabled = !operation.busy, onClick = { act(id, "pickup") }) {
                        Text("Забрал заказ")
                    }
                    "ON_THE_WAY" -> Button(enabled = !operation.busy, onClick = { completeId = id }) {
                        Text("Завершить доставку")
                    }
                }
            }
        }
    }
    val pendingCompletion = completeId
    if (pendingCompletion != null) {
        AlertDialog(
            onDismissRequest = { completeId = null },
            title = { Text("Заказ передан клиенту?") },
            confirmButton = {
                Button(onClick = { completeId = null; act(pendingCompletion, "complete") }) { Text("Подтвердить") }
            },
            dismissButton = { TextButton(onClick = { completeId = null }) { Text("Назад") } }
        )
    }
}

@Composable
private fun StatusButton(
    label: String,
    status: String,
    profile: JSONObject?,
    operation: Operation,
    gateway: Gateway,
    change: (JSONObject?) -> Unit
) {
    OutlinedButton(
        enabled = !operation.busy && profile.text("status") != status,
        onClick = { operation.run { change(gateway.data("/driver/status", "PUT", json("status" to status))) } }
    ) { Text(label) }
}
