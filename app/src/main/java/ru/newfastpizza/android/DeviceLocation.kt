package ru.newfastpizza.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

internal data class DeviceLocation(val point: GeoPoint?, val permitted: Boolean, val request: () -> Unit)

@Composable
internal fun rememberDeviceLocation(active: Boolean): DeviceLocation {
    val context = LocalContext.current
    val fine = Manifest.permission.ACCESS_FINE_LOCATION
    val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    var permissionRevision by remember { mutableLongStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionRevision++
    }
    val precise = remember(active, permissionRevision) { context.hasPermission(fine) }
    val approximate = remember(active, permissionRevision) { context.hasPermission(coarse) }
    var location by remember { mutableStateOf<Location?>(null) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtimeNanos()) }
    LaunchedEffect(active) {
        while (active) {
            now = SystemClock.elapsedRealtimeNanos()
            delay(2_000)
        }
    }

    DisposableEffect(active, precise, approximate) {
        val manager = context.getSystemService(LocationManager::class.java)
        location = null
        val listener = object : LocationListener {
            override fun onLocationChanged(position: Location) {
                if ((location?.elapsedRealtimeNanos ?: 0L) < position.elapsedRealtimeNanos) location = position
            }

            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit

            @Deprecated("Required by LocationListener on Android 9")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        if (active && (precise || approximate)) {
            val providers = buildList {
                if (precise) add(LocationManager.GPS_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
            }
            providers.filter { it in manager.allProviders }.forEach { provider ->
                try {
                    val previous = manager.getLastKnownLocation(provider)
                    if (previous != null) listener.onLocationChanged(previous)
                    manager.requestLocationUpdates(provider, 2_000L, 0f, listener, Looper.getMainLooper())
                } catch (_: SecurityException) {
                    location = null
                }
            }
        }
        onDispose { manager.removeUpdates(listener) }
    }
    val point = location?.takeIf { active && now - it.elapsedRealtimeNanos < 30_000_000_000L }
        ?.let { GeoPoint(it.latitude, it.longitude) }
    return DeviceLocation(point, precise || approximate) { launcher.launch(arrayOf(fine, coarse)) }
}

private fun Context.hasPermission(permission: String): Boolean =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
