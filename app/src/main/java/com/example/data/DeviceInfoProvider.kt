package com.example.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.os.BatteryManager
import android.os.Build
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.example.data.model.ContactPersonItem
import com.example.data.model.InstalledAppItem
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

class DeviceInfoProvider(private val context: Context) {

    suspend fun getInstalledApps(): List<InstalledAppItem> = withContext(Dispatchers.IO) {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val pm = context.packageManager
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        resolveInfos
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm).toString().trim()
                if (label.isEmpty()) null else InstalledAppItem(label = label, packageName = pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
    }

    suspend fun getContacts(query: String = ""): List<ContactPersonItem> = withContext(Dispatchers.IO) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return@withContext emptyList()

        val result = mutableListOf<ContactPersonItem>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = if (query.isNotBlank()) {
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        } else {
            null
        }
        val selectionArgs = if (query.isNotBlank()) arrayOf("%$query%") else null

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext() && result.size < 200) {
                val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                val number = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                if (name.isNotBlank() && number.isNotBlank()) {
                    result.add(ContactPersonItem(name.trim(), number.trim()))
                }
            }
        }
        result.distinctBy { "${it.name}|${it.phoneNumber.filter { ch -> ch.isDigit() }}" }
    }

    fun getBatteryStatusText(): String {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        if (level < 0 || scale <= 0) return "Battery level could not be read."
        val pct = (level * 100) / scale
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return if (charging) "Battery is at $pct percent and charging." else "Battery is at $pct percent."
    }

    fun getCurrentTimeText(): String {
        val formatter = SimpleDateFormat("EEEE, MMMM d, h:mm a", Locale.getDefault())
        return "It is ${formatter.format(Date())}."
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentAddressSummary(includeNearbyHint: Boolean = false): String =
        withContext(Dispatchers.IO) {
            val fineGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val coarseGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (!fineGranted && !coarseGranted) {
                return@withContext "Location permission is turned off. Please allow Location in Permissions & Help."
            }

            val client = LocationServices.getFusedLocationProviderClient(context)
            val location: android.location.Location? = suspendCancellableCoroutine<android.location.Location?> { cont ->
                val cts = CancellationTokenSource()
                client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
                    .addOnSuccessListener { loc ->
                        if (loc != null) {
                            cont.resume(loc)
                        } else {
                            client.lastLocation
                                .addOnSuccessListener { last -> cont.resume(last) }
                                .addOnFailureListener { cont.resume(null) }
                        }
                    }
                    .addOnFailureListener {
                        client.lastLocation
                            .addOnSuccessListener { last -> cont.resume(last) }
                            .addOnFailureListener { cont.resume(null) }
                    }
                cont.invokeOnCancellation { cts.cancel() }
            }
            if (location == null) {
                return@withContext "Could not find your location right now. Make sure GPS is turned on."
            }

            val addresses = lookupAddresses(location.latitude, location.longitude)
            val primary = addresses.firstOrNull()
            if (primary != null) {
                val parts = listOfNotNull(
                    primary.featureName,
                    primary.thoroughfare,
                    primary.subLocality,
                    primary.locality,
                    primary.adminArea
                ).distinct().filter { it.isNotBlank() }
                val addressText = if (parts.isNotEmpty()) parts.joinToString(", ") else primary.getAddressLine(0).orEmpty()
                if (includeNearbyHint && addresses.size > 1) {
                    val nearby = addresses.drop(1)
                        .mapNotNull { it.featureName ?: it.subLocality ?: it.thoroughfare }
                        .distinct()
                        .take(3)
                    if (nearby.isNotEmpty()) {
                        return@withContext "You are near $addressText. Nearby areas include ${nearby.joinToString(", ")}."
                    }
                }
                "You are at $addressText."
            } else {
                val lat = String.format(Locale.US, "%.4f", location.latitude)
                val lng = String.format(Locale.US, "%.4f", location.longitude)
                "Location found at latitude $lat, longitude $lng. Street name needs internet connection."
            }
        }

    private suspend fun lookupAddresses(lat: Double, lng: Double): List<Address> {
        return runCatching {
            val geocoder = Geocoder(context, Locale.getDefault())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(lat, lng, 5) { list ->
                        cont.resume(list)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(lat, lng, 5).orEmpty()
            }
        }.getOrDefault(emptyList())
    }
}
