package ru.newfastpizza.android

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
internal fun EmbeddedDeliveryMap(
    destination: GeoPoint,
    position: GeoPoint?,
    route: List<GeoPoint>,
    onSelect: ((GeoPoint) -> Unit)?
) {
    if (onSelect != null) Text("Встроенная карта недоступна. Введите адрес или используйте свою геопозицию.")
}
