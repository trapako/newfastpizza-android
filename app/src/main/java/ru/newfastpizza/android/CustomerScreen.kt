package ru.newfastpizza.android

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONObject

private enum class CustomerTab(val title: String) {
    MENU("Меню"), CART("Корзина"), ACTIVE("Заказ"), HISTORY("История")
}

@Composable
internal fun CustomerScreen(gateway: Gateway, operation: Operation, foreground: Boolean) {
    var tab by rememberSaveable { mutableStateOf(CustomerTab.MENU) }
    var orderId by rememberSaveable { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        CustomerTab.entries.forEach { item ->
            TextButton(
                enabled = !operation.busy && tab != item,
                onClick = {
                    operation.error = null
                    operation.message = null
                    if (item == CustomerTab.ACTIVE) orderId = null
                    tab = item
                }
            ) { Text(item.title) }
        }
    }
    key(tab) {
        when (tab) {
            CustomerTab.MENU -> Menu(gateway, operation)
            CustomerTab.CART -> Cart(gateway, operation, foreground) { id ->
                orderId = id
                tab = CustomerTab.ACTIVE
            }
            CustomerTab.ACTIVE -> ActiveOrder(gateway, operation, foreground, orderId)
            CustomerTab.HISTORY -> History(gateway, operation) { id ->
                orderId = id
                tab = CustomerTab.ACTIVE
            }
        }
    }
}

@Composable
private fun Menu(gateway: Gateway, operation: Operation) {
    var menu by remember { mutableStateOf<List<JSONObject>?>(null) }
    fun reload() = operation.run { menu = gateway.menu() }
    LaunchedEffect(Unit) { reload() }

    Screen {
        Text("Меню", style = MaterialTheme.typography.headlineMedium)
        if (menu == null && !operation.busy) OutlinedButton(onClick = ::reload) { Text("Загрузить меню") }
        if (menu?.isEmpty() == true) Text("В меню пока нет позиций.")
        menu.orEmpty().forEach { pizza ->
            key(pizza.getLong("id")) {
                Panel {
                    PizzaImage(pizza.text("imageKey"))
                    Text(pizza.text("name"), style = MaterialTheme.typography.titleLarge)
                    Text(pizza.text("description"))
                    val ingredients = pizza.optJSONArray("ingredients")
                    if (ingredients != null && ingredients.length() > 0) {
                        Text((0 until ingredients.length()).joinToString(", ") { ingredients.optString(it) })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(rubles(pizza.text("price")), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Button(enabled = !operation.busy, onClick = {
                            operation.run {
                                gateway.data("/cart/items", "POST", json("menuItemId" to pizza.getLong("id"), "quantity" to 1))
                                operation.message = pizza.text("name") + " — в корзине"
                            }
                        }) { Text("Добавить") }
                    }
                }
            }
        }
    }
}

@Composable
private fun PizzaImage(imageKey: String) {
    val context = LocalContext.current
    val knownAssets = setOf("pizza-margherita", "pizza-pepperoni", "pizza-ham-mushroom", "pizza-four-cheese")
    val image = remember(imageKey) {
        if (imageKey !in knownAssets) null else context.assets.open(imageKey + ".png").use { stream ->
            BitmapFactory.decodeStream(stream)?.asImageBitmap()
        }
    }
    if (image != null) Image(image, null, Modifier.fillMaxWidth().height(166.dp), contentScale = ContentScale.Fit)
}

@Composable
private fun Cart(gateway: Gateway, operation: Operation, foreground: Boolean, onOrder: (String) -> Unit) {
    var cart by remember { mutableStateOf<JSONObject?>(null) }
    var checkout by rememberSaveable { mutableStateOf(false) }
    fun reload() = operation.run { cart = gateway.data("/cart") }
    LaunchedEffect(Unit) { reload() }

    Screen {
        if (checkout && cart != null && cart.objects("items").isNotEmpty()) {
            BackHandler(enabled = !operation.busy) { checkout = false }
            Checkout(gateway, operation, foreground, onBack = { checkout = false }, onOrder = onOrder)
        } else {
            Text("Корзина", style = MaterialTheme.typography.headlineMedium)
            if (cart == null && !operation.busy) OutlinedButton(onClick = ::reload) { Text("Загрузить корзину") }
            val items = cart.objects("items")
            if (cart != null && items.isEmpty()) Text("Корзина пуста.")
            items.forEach { item ->
                val path = "/cart/items/" + item.getLong("menuItemId")
                val quantity = item.getInt("quantity")
                Panel {
                    Text(item.text("name"), style = MaterialTheme.typography.titleMedium)
                    Text(rubles(item.text("unitPrice")) + " за шт. · " + rubles(item.text("lineTotal")))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = !operation.busy && quantity > 1, onClick = {
                            operation.run { cart = gateway.data(path, "PATCH", json("quantity" to quantity - 1)) }
                        }) { Text("−") }
                        Text(quantity.toString())
                        TextButton(enabled = !operation.busy && quantity < 20, onClick = {
                            operation.run { cart = gateway.data(path, "PATCH", json("quantity" to quantity + 1)) }
                        }) { Text("+") }
                        TextButton(enabled = !operation.busy, onClick = {
                            operation.run { cart = gateway.data(path, "DELETE") }
                        }) { Text("Удалить") }
                    }
                }
            }
            if (items.isNotEmpty()) {
                Text("Итого " + rubles(cart.text("total")), style = MaterialTheme.typography.titleLarge)
                Button(enabled = !operation.busy, onClick = { checkout = true }) { Text("К оформлению") }
            }
        }
    }
}

@Composable
private fun Checkout(gateway: Gateway, operation: Operation, foreground: Boolean, onBack: () -> Unit, onOrder: (String) -> Unit) {
    var city by rememberSaveable { mutableStateOf("Нижний Новгород") }
    var street by rememberSaveable { mutableStateOf("") }
    var building by rememberSaveable { mutableStateOf("") }
    var apartment by rememberSaveable { mutableStateOf("") }
    var latitude by rememberSaveable { mutableStateOf<Double?>(null) }
    var longitude by rememberSaveable { mutableStateOf<Double?>(null) }
    var phone by rememberSaveable { mutableStateOf("") }
    var estimate by remember { mutableStateOf<JSONObject?>(null) }
    var byCoordinates by rememberSaveable { mutableStateOf(false) }
    val gps = rememberDeviceLocation(byCoordinates && foreground)
    val mapCenter = GeoPoint(56.3287, 44.0020)
    val point = latitude?.let { lat -> longitude?.let { lon -> GeoPoint(lat, lon) } }

    fun selectPoint(selected: GeoPoint) {
        latitude = selected.latitude
        longitude = selected.longitude
        estimate = null
    }

    TextButton(onClick = onBack, enabled = !operation.busy) { Text("Вернуться в корзину") }
    Text("Доставка", style = MaterialTheme.typography.headlineMedium)
    Row {
        TextButton(onClick = { byCoordinates = false; estimate = null }, enabled = byCoordinates && !operation.busy) {
            Text("По адресу")
        }
        TextButton(onClick = { byCoordinates = true; estimate = null }, enabled = !byCoordinates && !operation.busy) {
            Text("На карте")
        }
    }
    if (byCoordinates) {
        DeliveryMap(
            destination = point ?: mapCenter,
            onSelect = { selected -> if (!operation.busy) selectPoint(selected) }
        )
        Text(if (point == null) "Точка доставки пока не выбрана." else "Точка доставки выбрана.")
        TextButton(onClick = {
            val current = gps.point
            if (current != null) selectPoint(current)
            else if (!gps.permitted) gps.request()
        }, enabled = !operation.busy && (!gps.permitted || gps.point != null)) {
            Text(if (gps.permitted && gps.point == null) "Ожидаем геопозицию…" else "Использовать мою геопозицию")
        }
    } else {
        Field("Город", city, { city = it; estimate = null }, enabled = !operation.busy)
        Field("Улица", street, { street = it; estimate = null }, enabled = !operation.busy)
        Field("Дом", building, { building = it; estimate = null }, enabled = !operation.busy)
    }
    Field("Квартира (необязательно)", apartment, { apartment = it }, enabled = !operation.busy)
    Field("Телефон", phone, { phone = it }, KeyboardType.Phone, enabled = !operation.busy)

    val addressParts = listOf(city.trim(), street.trim(), building.trim())
    val streetAddress = addressParts.joinToString(", ")
    val apartmentLabel = apartment.trim().takeIf(String::isNotEmpty)?.let { "кв. " + it }
    val addressLabel = listOfNotNull(
        streetAddress.takeUnless { byCoordinates },
        apartmentLabel
    ).joinToString(", ")
    val addressTooLong = addressLabel.length > 500
    val place = when {
        byCoordinates -> point?.body()
        addressParts.all(String::isNotEmpty) -> json("text" to streetAddress)
        else -> null
    }
    if (addressTooLong) Text("Адрес вместе с квартирой должен содержать не более 500 символов.")
    OutlinedButton(
        enabled = !operation.busy && place != null && !addressTooLong,
        onClick = {
            operation.run {
                try {
                    estimate = gateway.data("/orders/estimate", "POST", json("address" to checkNotNull(place)))
                } catch (failure: ApiFailure) {
                    if (!byCoordinates && failure.status == 503) {
                        operation.error = "Не удалось рассчитать доставку по адресу. Выберите точку на карте или повторите попытку позже."
                    } else {
                        throw failure
                    }
                }
            }
        }
    ) { Text("Рассчитать доставку") }
    val quote = estimate
    if (quote != null) {
        Panel {
            val resolved = quote.text("resolvedAddress")
            if (resolved.isNotBlank()) Text(resolved)
            if (apartmentLabel != null) Text(apartmentLabel)
            Text("Примерное время " + quote.getInt("etaMinutes") + " мин.")
            Text("Расстояние " + quote.getInt("distanceMeters") + " м")
            Text("Сумма заказа " + rubles(quote.text("itemsTotal")))
        }
        Button(
            enabled = !operation.busy && !addressTooLong && accountPhone.matches(phone.trim()),
            onClick = {
                operation.run {
                    val destination = checkNotNull(GeoPoint.from(quote)).body()
                    if (addressLabel.isNotBlank()) destination.put("text", addressLabel)
                    val order = checkNotNull(gateway.data("/orders", "POST", json("phone" to phone.trim(), "address" to destination)))
                    onOrder(order.getString("id"))
                }
            }
        ) { Text("Оформить заказ") }
        if (phone.isNotBlank() && !accountPhone.matches(phone.trim())) {
            Text("Введите 10–15 цифр. В начале можно указать +.")
        }
    }
}

@Composable
private fun ActiveOrder(gateway: Gateway, operation: Operation, foreground: Boolean, initialId: String?) {
    var order by remember { mutableStateOf<JSONObject?>(null) }
    var tracking by remember { mutableStateOf<JSONObject?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var pollError by remember { mutableStateOf<String?>(null) }
    var confirm by rememberSaveable { mutableStateOf(false) }

    suspend fun refresh() {
        val knownId = initialId ?: order.text("id")
        val current = if (knownId.isBlank()) gateway.optional("/orders/active") else gateway.data("/orders/" + knownId)
        order = current
        loaded = true
        tracking = if (current.text("status") in listOf("PREPARING", "ON_THE_WAY")) {
            gateway.optional("/tracking/orders/" + current.text("id"))
        } else null
    }
    LaunchedEffect(foreground, operation.busy) {
        if (!foreground || operation.busy) return@LaunchedEffect
        while (true) {
            try {
                refresh()
                pollError = null
            } catch (failure: Exception) {
                pollError = operation.explain(failure)
            }
            if (pollError == null && order.text("status") in listOf("DELIVERED", "CANCELLED")) break
            delay(4_000)
        }
    }

    Screen {
        Text(if (initialId == null) "Активный заказ" else "Заказ", style = MaterialTheme.typography.headlineMedium)
        pollError?.let { Notice(it, true) }
        if (order == null) {
            if (pollError == null) Text(if (loaded) "Активного заказа нет." else "Загружаем заказ…")
        } else {
            val current = checkNotNull(order)
            OrderSummary(current)
            for (item in current.objects("items")) {
                Text(item.text("name") + " × " + item.text("quantity"))
            }
            if (current.text("status") in listOf("CREATED", "ASSIGNED")) {
                OutlinedButton(onClick = { confirm = true }, enabled = !operation.busy) { Text("Отменить заказ") }
            }
            val trackingSnapshot = tracking
            if (trackingSnapshot != null && current.text("status") in listOf("PREPARING", "ON_THE_WAY")) {
                val driver = trackingSnapshot.optJSONObject("driver")
                val position = GeoPoint.from(driver?.optJSONObject("location"))
                val destination = GeoPoint.from(trackingSnapshot.optJSONObject("destination"))
                val route = trackingSnapshot.objects("route").mapNotNull(GeoPoint::from)
                Panel {
                    Text("Отслеживание доставки", style = MaterialTheme.typography.titleMedium)
                    if (driver != null) Text("Курьер " + driver.text("firstName"))
                    val eta = trackingSnapshot.text("etaMinutes")
                    if (eta.isNotBlank()) Text("Около " + eta + " мин.")
                    if (position == null) Text("Позиция курьера пока недоступна.")
                    if (destination != null) DeliveryMap(destination, position, route)
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Отменить заказ?") },
            confirmButton = {
                Button(onClick = {
                    confirm = false
                    val path = "/orders/" + order.text("id") + "/cancel"
                    operation.run { order = gateway.data(path, "POST") }
                }) { Text("Отменить заказ") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Оставить заказ") } }
        )
    }
}

@Composable
private fun History(gateway: Gateway, operation: Operation, onOrder: (String) -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    var response by remember { mutableStateOf<JSONObject?>(null) }
    fun load(target: Int) = operation.run {
        response = gateway.data("/orders?page=" + target)
        page = target
    }
    LaunchedEffect(Unit) { load(page) }
    Screen {
        Text("История заказов", style = MaterialTheme.typography.headlineMedium)
        if (response == null && !operation.busy) OutlinedButton(onClick = { load(page) }) { Text("Загрузить историю") }
        val orders = response.objects("content")
        if (response != null && orders.isEmpty()) Text("У вас пока нет заказов.")
        orders.forEach { order ->
            OrderSummary(order) {
                TextButton(enabled = !operation.busy, onClick = { onOrder(order.getString("id")) }) { Text("Подробнее") }
            }
        }
        if ((response?.optInt("totalPages") ?: 0) > 1) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !operation.busy && page > 0, onClick = { load(page - 1) }) { Text("Назад") }
                Text((page + 1).toString())
                TextButton(
                    enabled = !operation.busy && page + 1 < (response?.optInt("totalPages") ?: 0),
                    onClick = { load(page + 1) }
                ) { Text("Далее") }
            }
        }
    }
}

@Composable
private fun OrderSummary(order: JSONObject, actions: @Composable () -> Unit = {}) {
    Panel {
        Text(order.text("statusLabel").replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.titleLarge)
        val timestamp = order.text("createdAt")
        if (timestamp.isNotBlank()) Text(runCatching {
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault()).format(Instant.parse(timestamp))
        }.getOrDefault(timestamp))
        val address = order.optJSONObject("address")
        val place = address.text("text").ifBlank { GeoPoint.from(address)?.label().orEmpty() }
        if (place.isNotBlank()) Text(place)
        Text(rubles(order.text("total")))
        actions()
    }
}

internal fun rubles(value: String): String {
    val number = value.toBigDecimalOrNull() ?: BigDecimal.ZERO
    return NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).format(number) + " ₽"
}
