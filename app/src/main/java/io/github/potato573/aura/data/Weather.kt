package io.github.potato573.aura.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Current weather from Open-Meteo (free, no account or key), for the phone's rough location.
 * Only the coarse position (about a city block to a few km) is sent, rounded to 2 decimals.
 * Network calls run on the caller's worker thread.
 */
object Weather {

    data class Reading(
        val temp: Double,
        val code: Int,
        val isDay: Boolean,
        val high: Double,
        val low: Double,
        val city: String,
        val at: Long,
    ) {
        fun encode(): String = JSONObject().apply {
            put("t", temp); put("c", code); put("d", isDay); put("hi", high); put("lo", low); put("city", city); put("at", at)
        }.toString()

        companion object {
            fun decode(s: String?): Reading? = try {
                if (s == null) null else JSONObject(s).let {
                    Reading(it.getDouble("t"), it.getInt("c"), it.optBoolean("d", true), it.getDouble("hi"), it.getDouble("lo"), it.optString("city"), it.getLong("at"))
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    /** What the sky looks like, grouped from the WMO weather codes Open-Meteo returns. */
    enum class Sky { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, STORM }

    fun sky(code: Int): Sky = when (code) {
        0 -> Sky.CLEAR
        1, 2 -> Sky.PARTLY
        3 -> Sky.CLOUDY
        45, 48 -> Sky.FOG
        51, 53, 55, 56, 57 -> Sky.DRIZZLE
        61, 63, 65, 66, 67, 80, 81, 82 -> Sky.RAIN
        71, 73, 75, 77, 85, 86 -> Sky.SNOW
        95, 96, 99 -> Sky.STORM
        else -> Sky.CLOUDY
    }

    fun allowed(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Last position the phone already knows (no GPS is switched on for this). */
    @Suppress("MissingPermission")
    fun lastLocation(context: Context): Location? {
        if (!allowed(context)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return try {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        } catch (e: Exception) {
            null
        }
    }

    /** Fetches the reading for [loc]; null when offline or the service fails. */
    fun fetch(context: Context, loc: Location): Reading? {
        val lat = String.format(Locale.US, "%.2f", loc.latitude)
        val lon = String.format(Locale.US, "%.2f", loc.longitude)
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min" +
                "&timezone=auto&forecast_days=1",
        )
        val json = try {
            val c = url.openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            try {
                if (c.responseCode != 200) return null
                c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            return null
        }
        return try {
            val o = JSONObject(json)
            val cur = o.getJSONObject("current")
            val daily = o.getJSONObject("daily")
            Reading(
                temp = cur.getDouble("temperature_2m"),
                code = cur.getInt("weather_code"),
                isDay = cur.optInt("is_day", 1) == 1,
                high = daily.getJSONArray("temperature_2m_max").getDouble(0),
                low = daily.getJSONArray("temperature_2m_min").getDouble(0),
                city = cityName(context, loc),
                at = System.currentTimeMillis(),
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun cityName(context: Context, loc: Location): String = try {
        @Suppress("DEPRECATION")
        val a = android.location.Geocoder(context, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()
        a?.locality ?: a?.subAdminArea ?: a?.adminArea ?: ""
    } catch (e: Exception) {
        ""
    }
}
