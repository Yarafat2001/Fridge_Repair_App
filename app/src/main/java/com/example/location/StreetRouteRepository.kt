package com.example.location

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.LruCache
import com.example.data.model.ParvezServiceCatalog
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class StreetRouteResult(
  val points: List<Pair<Double, Double>>,
  val distanceKm: Double,
  val durationMinutes: Int,
  val isRoadRoute: Boolean = true,
)

object StreetRouteRepository {
  private val routeCache = LruCache<String, StreetRouteResult>(64)

  private fun cacheKey(
    startLat: Double,
    startLng: Double,
    endLat: Double,
    endLng: Double,
  ): String = String.format(Locale.US, "%.4f,%.4f->%.4f,%.4f", startLat, startLng, endLat, endLng)

  fun configuredMapsApiKey(context: Context): String? =
    runCatching {
      val appInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
          )
        } else {
          @Suppress("DEPRECATION")
          context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
        }
      val key = appInfo.metaData?.getString("com.google.android.geo.API_KEY")?.trim().orEmpty()
      key.takeIf { it.startsWith("AIza") && it.length >= 30 && it.none { ch -> ch.isWhitespace() } }
    }.getOrNull()

  suspend fun fetchDrivingRoute(
    startLat: Double,
    startLng: Double,
    endLat: Double,
    endLng: Double,
    googleMapsApiKey: String? = null,
  ): StreetRouteResult? {
    val straightKm = ParvezServiceCatalog.haversineKm(startLat, startLng, endLat, endLng)
    if (straightKm * 1000.0 < 25.0) {
      return StreetRouteResult(
        points = listOf(startLat to startLng, endLat to endLng),
        distanceKm = straightKm,
        durationMinutes = 1,
        isRoadRoute = true,
      )
    }

    val key = cacheKey(startLat, startLng, endLat, endLng)
    synchronized(routeCache) {
      routeCache.get(key)?.let { return it }
    }

    return withContext(Dispatchers.IO) {
      var resolved: StreetRouteResult? = null

      val cleanApiKey = googleMapsApiKey?.trim().orEmpty()
      if (cleanApiKey.startsWith("AIza") && cleanApiKey.length >= 30) {
        val directionsUrl = String.format(
          Locale.US,
          "https://maps.googleapis.com/maps/api/directions/json?origin=%.6f,%.6f&destination=%.6f,%.6f&mode=driving&key=%s",
          startLat,
          startLng,
          endLat,
          endLng,
          cleanApiKey,
        )
        val body = downloadJsonText(directionsUrl)
        if (!body.isNullOrBlank()) {
          resolved = parseGoogleDirectionsJson(body, startLat, startLng, endLat, endLng)
        }
      }

      if (resolved == null) {
        val osrmUrls = listOf(
          String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson",
            startLng,
            startLat,
            endLng,
            endLat,
          ),
          String.format(
            Locale.US,
            "https://routing.openstreetmap.de/routed-car/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson",
            startLng,
            startLat,
            endLng,
            endLat,
          ),
        )
        for (url in osrmUrls) {
          val body = downloadJsonText(url)
          if (!body.isNullOrBlank()) {
            val candidate = parseOsrmRouteJson(body, startLat, startLng, endLat, endLng)
            if (candidate != null) {
              resolved = candidate
              break
            }
          }
        }
      }

      if (resolved != null && resolved.isRoadRoute && resolved.points.size >= 2) {
        synchronized(routeCache) {
          routeCache.put(key, resolved)
        }
      }
      resolved
    }
  }

  internal fun parseOsrmRouteJson(
    json: String,
    startLat: Double,
    startLng: Double,
    endLat: Double,
    endLng: Double,
  ): StreetRouteResult? =
    runCatching {
      val root = JSONObject(json)
      if (!root.optString("code").equals("Ok", ignoreCase = true)) return null
      val routes = root.optJSONArray("routes") ?: return null
      if (routes.length() == 0) return null
      val firstRoute = routes.getJSONObject(0)
      val geometry = firstRoute.optJSONObject("geometry") ?: return null
      val coords = geometry.optJSONArray("coordinates") ?: return null

      val rawPoints = ArrayList<Pair<Double, Double>>(coords.length() + 2)
      for (i in 0 until coords.length()) {
        val pair = coords.optJSONArray(i) ?: continue
        if (pair.length() < 2) continue
        val lng = pair.optDouble(0, Double.NaN)
        val lat = pair.optDouble(1, Double.NaN)
        if (!lat.isNaN() && !lng.isNaN()) {
          rawPoints.add(lat to lng)
        }
      }
      if (rawPoints.size < 2) return null

      val points = snapRouteEndpoints(rawPoints, startLat, startLng, endLat, endLng)
      val distanceMeters = firstRoute.optDouble("distance", 0.0)
      val durationSeconds = firstRoute.optDouble("duration", 0.0)
      val distanceKm =
        if (distanceMeters > 0.0) distanceMeters / 1000.0
        else ParvezServiceCatalog.haversineKm(startLat, startLng, endLat, endLng)
      val durationMin =
        if (durationSeconds > 0.0) (durationSeconds / 60.0).roundToInt().coerceAtLeast(1)
        else ((distanceKm / 18.0) * 60.0).roundToInt().coerceAtLeast(3)

      StreetRouteResult(
        points = points,
        distanceKm = distanceKm,
        durationMinutes = durationMin,
        isRoadRoute = true,
      )
    }.getOrNull()

  internal fun parseGoogleDirectionsJson(
    json: String,
    startLat: Double,
    startLng: Double,
    endLat: Double,
    endLng: Double,
  ): StreetRouteResult? =
    runCatching {
      val root = JSONObject(json)
      if (!root.optString("status").equals("OK", ignoreCase = true)) return null
      val routes = root.optJSONArray("routes") ?: return null
      if (routes.length() == 0) return null
      val firstRoute = routes.getJSONObject(0)
      val encoded = firstRoute.optJSONObject("overview_polyline")?.optString("points").orEmpty()
      val decoded = decodeGooglePolyline(encoded)
      if (decoded.size < 2) return null

      val legs = firstRoute.optJSONArray("legs")
      val firstLeg = if (legs != null && legs.length() > 0) legs.getJSONObject(0) else null
      val distanceMeters = firstLeg?.optJSONObject("distance")?.optDouble("value", 0.0) ?: 0.0
      val durationSeconds = firstLeg?.optJSONObject("duration")?.optDouble("value", 0.0) ?: 0.0
      val distanceKm =
        if (distanceMeters > 0.0) distanceMeters / 1000.0
        else ParvezServiceCatalog.haversineKm(startLat, startLng, endLat, endLng)
      val durationMin =
        if (durationSeconds > 0.0) (durationSeconds / 60.0).roundToInt().coerceAtLeast(1)
        else ((distanceKm / 18.0) * 60.0).roundToInt().coerceAtLeast(3)

      StreetRouteResult(
        points = snapRouteEndpoints(decoded, startLat, startLng, endLat, endLng),
        distanceKm = distanceKm,
        durationMinutes = durationMin,
        isRoadRoute = true,
      )
    }.getOrNull()

  internal fun decodeGooglePolyline(encoded: String): List<Pair<Double, Double>> {
    if (encoded.isBlank()) return emptyList()
    val result = ArrayList<Pair<Double, Double>>()
    var index = 0
    val len = encoded.length
    var lat = 0
    var lng = 0

    while (index < len) {
      var b: Int
      var shift = 0
      var acc = 0
      do {
        if (index >= len) break
        b = encoded[index++].code - 63
        acc = acc or ((b and 0x1f) shl shift)
        shift += 5
      } while (b >= 0x20)
      val dLat = if ((acc and 1) != 0) (acc shr 1).inv() else (acc shr 1)
      lat += dLat

      shift = 0
      acc = 0
      do {
        if (index >= len) break
        b = encoded[index++].code - 63
        acc = acc or ((b and 0x1f) shl shift)
        shift += 5
      } while (b >= 0x20)
      val dLng = if ((acc and 1) != 0) (acc shr 1).inv() else (acc shr 1)
      lng += dLng

      result.add((lat / 1e5) to (lng / 1e5))
    }
    return result
  }

  private fun snapRouteEndpoints(
    rawPoints: List<Pair<Double, Double>>,
    startLat: Double,
    startLng: Double,
    endLat: Double,
    endLng: Double,
  ): List<Pair<Double, Double>> {
    val result = ArrayList<Pair<Double, Double>>(rawPoints.size + 2)
    val first = rawPoints.first()
    if (ParvezServiceCatalog.haversineKm(startLat, startLng, first.first, first.second) * 1000.0 > 12.0) {
      result.add(startLat to startLng)
    }
    result.addAll(rawPoints)
    val last = rawPoints.last()
    if (ParvezServiceCatalog.haversineKm(endLat, endLng, last.first, last.second) * 1000.0 > 12.0) {
      result.add(endLat to endLng)
    }
    return result
  }

  private fun downloadJsonText(urlStr: String): String? =
    runCatching {
      val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
        connectTimeout = 4_000
        readTimeout = 6_000
        setRequestProperty(
          "User-Agent",
          "ParvezRefrigerationAndroid/1.0 (+https://parvez-refrigeration.app)",
        )
        setRequestProperty("Accept", "application/json")
      }
      try {
        if (conn.responseCode in 200..299) {
          conn.inputStream.bufferedReader().use { it.readText() }
        } else {
          null
        }
      } finally {
        conn.disconnect()
      }
    }.getOrNull()
}
