package ru.newfastpizza.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yandex.mapkit.MapKitFactory
import com.yandex.mapkit.geometry.Point
import com.yandex.mapkit.geometry.Polyline
import com.yandex.mapkit.map.CameraPosition
import com.yandex.mapkit.map.InputListener
import com.yandex.mapkit.map.Map
import com.yandex.mapkit.map.MapLoadedListener
import com.yandex.mapkit.mapview.MapView
import com.yandex.runtime.image.ImageProvider
import java.lang.ref.WeakReference
import kotlin.math.log2
import kotlinx.coroutines.delay

@Composable
internal fun EmbeddedDeliveryMap(
    destination: GeoPoint,
    position: GeoPoint?,
    route: List<GeoPoint>,
    onSelect: ((GeoPoint) -> Unit)?
) {
    if (BuildConfig.MAPKIT_API_KEY.isEmpty()) {
        if (onSelect != null) Text("Встроенная карта недоступна. Введите адрес или используйте свою геопозицию.")
        return
    }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val selection by rememberUpdatedState(onSelect)
    val mapView = remember {
        initializeMapKit(context.applicationContext)
        MapView(context).also { view ->
            val points = route + destination + listOfNotNull(position)
            val latitudes = points.map(GeoPoint::latitude)
            val longitudes = points.map(GeoPoint::longitude)
            val south = latitudes.min()
            val north = latitudes.max()
            val west = longitudes.min()
            val east = longitudes.max()
            val span = maxOf(north - south, east - west, 0.006)
            val zoom = (log2(180 / span) - 0.3).coerceIn(2.0, 15.0).toFloat()
            view.mapWindow.map.move(CameraPosition(Point((north + south) / 2, (east + west) / 2), zoom, 0f, 0f))
        }
    }
    // Если ключ MapKit неверный (или выдан не для «MapKit Mobile SDK»), карта рисует только серую сетку
    // и логотип без ошибки в интерфейсе. Ждём событие «карта загружена» и, если его нет, показываем подсказку.
    var mapLoaded by remember { mutableStateOf(false) }
    var loadTimedOut by remember { mutableStateOf(false) }
    // MapKit хранит слушатель по слабой ссылке, поэтому сильную ссылку держит remember.
    val loadedListener = remember { MapLoadedListener { mapLoaded = true } }
    LaunchedEffect(mapView) {
        mapView.mapWindow.map.setMapLoadedListener(
            WeakReference(loadedListener)
        )
        delay(MAP_LOAD_TIMEOUT_MS)
        if (!mapLoaded) loadTimedOut = true
    }
    val destinationMarker = remember { marker(0xFFA83C1F.toInt()) }
    val positionMarker = remember { marker(0xFF2459B4.toInt()) }
    val input: InputListener = remember {
        object : InputListener {
            override fun onMapTap(map: Map, point: Point) {
                selection?.invoke(GeoPoint(point.latitude, point.longitude))
            }

            override fun onMapLongTap(map: Map, point: Point) = onMapTap(map, point)
        }
    }
    DisposableEffect(mapView, lifecycle, input) {
        val map = mapView.mapWindow.map
        val listener = WeakReference(input)
        map.addInputListener(listener)
        var started = false
        fun stop() {
            if (!started) return
            mapView.onStop()
            MapKitFactory.getInstance().onStop()
            started = false
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    MapKitFactory.getInstance().onStart()
                    mapView.onStart()
                    started = true
                }
                Lifecycle.Event.ON_STOP -> stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            map.removeInputListener(listener)
            stop()
        }
    }

    AndroidView(
        factory = { viewContext ->
            object : FrameLayout(viewContext) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    val handled = super.dispatchTouchEvent(event)
                    if (!handled || event.actionMasked == MotionEvent.ACTION_UP ||
                        event.actionMasked == MotionEvent.ACTION_CANCEL
                    ) {
                        parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    return handled
                }
            }.apply {
                addView(mapView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            }
        },
        modifier = Modifier.fillMaxWidth().height(246.dp)
    ) {
        val objects = mapView.mapWindow.map.mapObjects
        objects.clear()
        if (route.size >= 2) {
            objects.addPolyline(Polyline(route.map(GeoPoint::mapPoint))).apply {
                setStrokeColor(0xFFA83C1F.toInt())
            }
        }
        objects.addPlacemark().apply {
            geometry = destination.mapPoint()
            setIcon(destinationMarker)
        }
        if (position != null) objects.addPlacemark().apply {
            geometry = position.mapPoint()
            setIcon(positionMarker)
        }
    }
    if (loadTimedOut && !mapLoaded) Text(
        "Карта не загрузилась. Проверьте интернет на устройстве и ключ MAPKIT_API_KEY в local.properties: " +
            "нужен ключ «MapKit Mobile SDK» из Кабинета разработчика Яндекса, новый ключ активируется до 15 минут. " +
            "Точку всё равно можно выбрать касанием или указать адрес.",
        color = MaterialTheme.colorScheme.error
    )
    if (onSelect != null) Text("Коснитесь карты, чтобы выбрать точку доставки.")
    else if (position != null) Text("Синяя метка показывает текущую позицию.")
}

/** Сколько ждать первой полной отрисовки карты, прежде чем показать подсказку про ключ. */
private const val MAP_LOAD_TIMEOUT_MS = 10_000L

private fun GeoPoint.mapPoint() = Point(latitude, longitude)

private fun marker(color: Int): ImageProvider {
    val bitmap = Bitmap.createBitmap(34, 34, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(17f, 17f, 16f, paint)
    paint.color = color
    canvas.drawCircle(17f, 17f, 12f, paint)
    return ImageProvider.fromBitmap(bitmap)
}

private var mapKitInitialized = false

private fun initializeMapKit(context: android.content.Context) {
    if (mapKitInitialized) return
    MapKitFactory.setApiKey(BuildConfig.MAPKIT_API_KEY)
    MapKitFactory.initialize(context)
    mapKitInitialized = true
}
