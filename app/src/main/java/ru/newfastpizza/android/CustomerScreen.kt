package ru.newfastpizza.android

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = CreamSurface,
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CustomerTab.entries.forEach { item ->
                val selected = tab == item
                Surface(
                    modifier = Modifier.weight(1f),
                    color = if (selected) Terracotta else Color.Transparent,
                    shape = RoundedCornerShape(15.dp),
                    onClick = {
                        if (!operation.busy && !selected) {
                            operation.error = null
                            operation.message = null
                            if (item == CustomerTab.ACTIVE) orderId = null
                            tab = item
                        }
                    }
                ) {
                    Text(
                        text = item.title,
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = if (selected) Color.White else Ink,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }
    key(tab) {
        when (tab) {
            CustomerTab.MENU -> Menu(gateway, operation) { tab = CustomerTab.CART }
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
private fun Menu(gateway: Gateway, operation: Operation, onOpenCart: () -> Unit) {
    var menu by remember { mutableStateOf<List<JSONObject>?>(null) }
    // Корзина нужна меню, чтобы на каждой карточке показывать, сколько этой пиццы уже добавлено
    var cart by remember { mutableStateOf<JSONObject?>(null) }
    fun reload() = operation.run {
        menu = gateway.menu()
        cart = gateway.data("/cart")
    }
    LaunchedEffect(Unit) { reload() }
    val quantities = cart.objects("items").associate { it.getLong("menuItemId") to it.optInt("quantity") }

    /** Ставит количество позиции в корзине: 0 — удалить, иначе добавить или изменить. Ответ — новая корзина. */
    fun setQuantity(pizza: JSONObject, quantity: Int) = operation.run {
        val id = pizza.getLong("id")
        val path = "/cart/items/$id"
        cart = when {
            quantity <= 0 -> gateway.data(path, "DELETE")
            id !in quantities -> gateway.data("/cart/items", "POST", json("menuItemId" to id, "quantity" to quantity))
            else -> gateway.data(path, "PATCH", json("quantity" to quantity))
        }
        operation.message = if (quantity <= 0) pizza.text("name") + " — убрана из корзины"
        else pizza.text("name") + " — в корзине " + quantity + " шт."
    }

    Screen {
        Text("Меню", style = MaterialTheme.typography.headlineMedium)
        if (menu == null && !operation.busy) OutlinedButton(onClick = ::reload) { Text("Загрузить меню") }
        if (menu?.isEmpty() == true) Text("В меню пока нет позиций.")
        val count = cart?.optInt("itemsCount") ?: 0
        if (count > 0) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = CreamSurface,
                shape = RoundedCornerShape(16.dp),
                onClick = onOpenCart
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "В корзине " + count + " шт. на " + rubles(cart.text("total")),
                        Modifier.weight(1f),
                        color = Ink,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text("Открыть ›", color = Terracotta, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        menu.orEmpty().forEach { pizza ->
            key(pizza.getLong("id")) {
                Panel {
                    PizzaImage(pizza.text("imageKey"))
                    Text(pizza.text("name"), style = MaterialTheme.typography.titleLarge)
                    val ingredients = pizza.optJSONArray("ingredients")
                    val composition = if (ingredients == null) "" else
                        (0 until ingredients.length()).mapNotNull { index ->
                            ingredients.optString(index, "").trim().takeIf(String::isNotEmpty)
                        }.joinToString(", ")
                    if (composition.isNotBlank()) Text(composition)
                    val quantity = quantities[pizza.getLong("id")] ?: 0
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(rubles(pizza.text("price")), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (quantity == 0) {
                            Button(enabled = !operation.busy, onClick = { setQuantity(pizza, 1) }) { Text("Добавить") }
                        } else {
                            // Счётчик: сколько этой пиццы уже в корзине; − и + сразу меняют корзину на сервере
                            OutlinedButton(enabled = !operation.busy, onClick = { setQuantity(pizza, quantity - 1) }) { Text("−") }
                            Text(
                                quantity.toString(),
                                Modifier.padding(horizontal = 12.dp),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedButton(
                                enabled = !operation.busy && quantity < MAX_ITEM_QUANTITY,
                                onClick = { setQuantity(pizza, quantity + 1) }
                            ) { Text("+") }
                        }
                    }
                }
            }
        }
    }
}

/** Ограничение бэкенда: не больше 20 штук одной позиции (AddCartItemRequest, SetQuantityRequest). */
private const val MAX_ITEM_QUANTITY = 20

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

private val CreamSurface = Color(0xFFFFF7F1)
private val Terracotta = Color(0xFFC6532D)
private val Ink = Color(0xFF292725)
private val MutedInk = Color(0xFF77716C)

@Composable
private fun CheckoutModeButton(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier,
        color = if (selected) Terracotta else Color.Transparent,
        shape = RoundedCornerShape(15.dp),
        onClick = onClick,
        enabled = enabled
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 13.dp),
            color = if (selected) Color.White else Ink,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun CheckoutTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (keyboardType == KeyboardType.Phone) RussianPhoneMask
            else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Terracotta,
            unfocusedBorderColor = Color(0xFFD8C8BE),
            focusedLabelColor = Terracotta,
            cursorColor = Terracotta,
            focusedTextColor = Ink,
            unfocusedTextColor = Ink,
            focusedContainerColor = Color(0xFFFFFBF8),
            unfocusedContainerColor = Color(0xFFFFFBF8)
        )
    )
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

    // Эти значения нужны и основной форме, и блоку результата расчёта.
    // Поэтому они объявлены вне Column, чтобы оставаться доступными ниже.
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

    fun selectPoint(selected: GeoPoint) {
        latitude = selected.latitude
        longitude = selected.longitude
        estimate = null
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        TextButton(
            onClick = onBack,
            enabled = !operation.busy,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 4.dp)
        ) {
            Text("←  Вернуться в корзину", color = Terracotta, fontWeight = FontWeight.SemiBold)
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Доставка",
                style = MaterialTheme.typography.headlineLarge,
                color = Ink,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Укажите адрес, чтобы мы привезли пиццу как можно скорее",
                style = MaterialTheme.typography.bodyLarge,
                color = MutedInk
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = CreamSurface,
            shape = RoundedCornerShape(18.dp)
        ) {
            Row(
                modifier = Modifier.padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                CheckoutModeButton(
                    text = "По адресу",
                    selected = !byCoordinates,
                    modifier = Modifier.weight(1f),
                    enabled = !operation.busy
                ) {
                    byCoordinates = false
                    estimate = null
                }
                CheckoutModeButton(
                    text = "На карте",
                    selected = byCoordinates,
                    modifier = Modifier.weight(1f),
                    enabled = !operation.busy
                ) {
                    byCoordinates = true
                    estimate = null
                }
            }
        }

        if (byCoordinates) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = CreamSurface)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DeliveryMap(
                        destination = point ?: mapCenter,
                        onSelect = { selected -> if (!operation.busy) selectPoint(selected) }
                    )
                    Text(
                        if (point == null) "Коснитесь карты, чтобы выбрать точку доставки"
                        else "Точка доставки выбрана",
                        color = if (point == null) MutedInk else Terracotta,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    OutlinedButton(
                        onClick = {
                            val current = gps.point
                            if (current != null) selectPoint(current)
                            else if (!gps.permitted) gps.request()
                        },
                        enabled = !operation.busy && (!gps.permitted || gps.point != null),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Terracotta)
                    ) {
                        Text(
                            if (gps.permitted && gps.point == null) "Ожидаем геопозицию…"
                            else "Использовать мою геопозицию"
                        )
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CheckoutTextField(
                    value = city,
                    onValueChange = { city = it; estimate = null },
                    label = "Город",
                    enabled = !operation.busy
                )
                CheckoutTextField(
                    value = street,
                    onValueChange = { street = it; estimate = null },
                    label = "Улица",
                    enabled = !operation.busy
                )
                CheckoutTextField(
                    value = building,
                    onValueChange = { building = it; estimate = null },
                    label = "Дом",
                    enabled = !operation.busy
                )
            }
        }

        CheckoutTextField(
            value = apartment,
            onValueChange = { apartment = it },
            label = "Квартира (необязательно)",
            enabled = !operation.busy
        )
        CheckoutTextField(
            value = phone,
            onValueChange = { phone = phoneDigits(it) },
            label = "Телефон",
            keyboardType = KeyboardType.Phone,
            enabled = !operation.busy
        )

        if (phone.isNotEmpty() && phone.length != 10) InputHint(PhoneHint)

        if (addressTooLong) {
            Text(
                "Адрес вместе с квартирой должен содержать не более 500 символов.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Button(
            enabled = !operation.busy && place != null && !addressTooLong,
            onClick = {
                operation.run {
                    try {
                        estimate = null
                        estimate = gateway.data("/orders/estimate", "POST", json("address" to checkNotNull(place)))
                    } catch (failure: ApiFailure) {
                        if (!byCoordinates && failure.status == 503) {
                            operation.error = "Не удалось рассчитать доставку по адресу. Выберите точку на карте или повторите попытку позже."
                        } else {
                            throw failure
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(17.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Terracotta,
                contentColor = Color.White,
                disabledContainerColor = Terracotta.copy(alpha = 0.30f),
                disabledContentColor = Color.White.copy(alpha = 0.8f)
            )
        ) {
            Text("Рассчитать доставку  →", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }

    val quote = estimate
    if (quote != null) {
        val outsideDeliveryArea = quote.getInt("distanceMeters") > 5000
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = CreamSurface)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Расчёт доставки", style = MaterialTheme.typography.titleLarge, color = Ink, fontWeight = FontWeight.Bold)
                val resolved = quote.text("resolvedAddress")
                if (resolved.isNotBlank()) Text(resolved, color = MutedInk)
                if (apartmentLabel != null) Text(apartmentLabel, color = MutedInk)
                Text("Примерное время: " + quote.getInt("etaMinutes") + " мин.")
                Text("Расстояние: " + quote.getInt("distanceMeters") + " м")
                Text("Сумма заказа: " + rubles(quote.text("itemsTotal")), fontWeight = FontWeight.SemiBold)
            }
        }
        if (outsideDeliveryArea) {
            InputHint("Адрес вне зоны доставки. Максимальное расстояние от филиала — 5000 м.")
        }
        Button(
            enabled = !operation.busy && !addressTooLong && !outsideDeliveryArea && phone.length == 10,
            onClick = {
                operation.run {
                    val destination = checkNotNull(GeoPoint.from(quote)).body()
                    if (addressLabel.isNotBlank()) destination.put("text", addressLabel)
                    val order = checkNotNull(
                        gateway.data("/orders", "POST", json("phone" to ("+7" + phone), "address" to destination))
                    )
                    onOrder(order.getString("id"))
                }
            },
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(17.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White)
        ) {
            Text("Оформить заказ", fontWeight = FontWeight.Bold)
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
