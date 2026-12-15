package dev.azagra.tvlauncher.data

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Cálculo astronómico local (ecuaciones solares NOAA) de amanecer y anochecer sin red,
 * sin permisos de ubicación y sin escrituras en disco.
 */
object SolarSchedule {

    private const val ZENITH_DEG = 90.833 // Incluye refracción atmosférica estándar al amanecer/ocaso
    private const val FALLBACK_SUNRISE_MIN = 7 * 60 + 30 // 07:30
    private const val FALLBACK_SUNSET_MIN = 20 * 60      // 20:00

    private data class Coords(val latDeg: Double, val lonDeg: Double)

    // Coordenadas representativas por zona horaria común en Android TV (evita pedir GPS en TV Box).
    private val KNOWN_ZONES = mapOf(
        "Europe/Madrid" to Coords(40.42, -3.70),
        "Atlantic/Canary" to Coords(28.12, -15.43),
        "Europe/Lisbon" to Coords(38.72, -9.14),
        "Europe/Paris" to Coords(48.86, 2.35),
        "Europe/London" to Coords(51.51, -0.13),
        "Europe/Berlin" to Coords(52.52, 13.40),
        "Europe/Rome" to Coords(41.90, 12.50),
        "Europe/Amsterdam" to Coords(52.37, 4.90),
        "Europe/Brussels" to Coords(50.85, 4.35),
        "Europe/Zurich" to Coords(47.37, 8.54),
        "America/New_York" to Coords(40.71, -74.01),
        "America/Chicago" to Coords(41.88, -87.63),
        "America/Denver" to Coords(39.74, -104.99),
        "America/Los_Angeles" to Coords(34.05, -118.24),
        "America/Mexico_City" to Coords(19.43, -99.13),
        "America/Bogota" to Coords(4.71, -74.07),
        "America/Lima" to Coords(-12.05, -77.04),
        "America/Santiago" to Coords(-33.45, -70.67),
        "America/Argentina/Buenos_Aires" to Coords(-34.60, -58.38),
        "America/Buenos_Aires" to Coords(-34.60, -58.38),
        "America/Sao_Paulo" to Coords(-23.55, -46.63),
        "Asia/Tokyo" to Coords(35.68, 139.77),
        "Asia/Shanghai" to Coords(31.23, 121.47),
        "Asia/Hong_Kong" to Coords(22.32, 114.17),
        "Australia/Sydney" to Coords(-33.87, 151.21),
        "Pacific/Auckland" to Coords(-36.85, 174.76),
    )

    /**
     * Devuelve `true` si en `epochMillis` es de noche (antes del amanecer o a partir del anochecer)
     * para la zona horaria indicada.
     */
    fun isNightAt(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Boolean {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = epochMillis }
        val localMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        val daysInYear = cal.getActualMaximum(Calendar.DAY_OF_YEAR).coerceAtLeast(365)
        val offsetHours = timeZone.getOffset(epochMillis) / 3_600_000.0

        val coords = coordsForZone(timeZone)
        val bounds = computeSunriseSunsetMinutes(
            dayOfYear = dayOfYear,
            daysInYear = daysInYear,
            latDeg = coords.latDeg,
            lonDeg = coords.lonDeg,
            utcOffsetHours = offsetHours,
        )
        val (sunriseMin, sunsetMin) = bounds ?: (FALLBACK_SUNRISE_MIN to FALLBACK_SUNSET_MIN)
        return localMinutes < sunriseMin || localMinutes >= sunsetMin
    }

    fun resolveAppsDarkMode(mode: AppsThemeMode, isNight: Boolean): Boolean = when (mode) {
        AppsThemeMode.AUTO -> isNight
        AppsThemeMode.DARK -> true
        AppsThemeMode.LIGHT -> false
    }

    private fun coordsForZone(tz: TimeZone): Coords {
        KNOWN_ZONES[tz.id]?.let { return it }
        val rawHours = tz.rawOffset / 3_600_000.0
        val lon = (rawHours * 15.0).coerceIn(-180.0, 180.0)
        val id = tz.id
        val isSouthern = id.startsWith("Australia/") ||
            id.startsWith("America/Argentina") ||
            id == "America/Santiago" ||
            id == "America/Sao_Paulo" ||
            id == "America/Montevideo" ||
            id == "Africa/Johannesburg" ||
            id == "Pacific/Auckland"
        return Coords(latDeg = if (isSouthern) -34.0 else 40.0, lonDeg = lon)
    }

    /** Devuelve `(amanecerMinutosLocales, anochecerMinutosLocales)` o `null` en día/noche polar. */
    internal fun computeSunriseSunsetMinutes(
        dayOfYear: Int,
        daysInYear: Int,
        latDeg: Double,
        lonDeg: Double,
        utcOffsetHours: Double,
    ): Pair<Int, Int>? {
        val gamma = 2.0 * Math.PI / daysInYear * (dayOfYear - 1)

        // Ecuación del tiempo (en minutos) y declinación solar (en radianes) — NOAA.
        val eqTime = 229.18 * (
            0.000075 +
                0.001868 * cos(gamma) -
                0.032077 * sin(gamma) -
                0.014615 * cos(2.0 * gamma) -
                0.040849 * sin(2.0 * gamma)
            )
        val decl = 0.006918 -
            0.399912 * cos(gamma) +
            0.070257 * sin(gamma) -
            0.006758 * cos(2.0 * gamma) +
            0.000907 * sin(2.0 * gamma) -
            0.002697 * cos(3.0 * gamma) +
            0.00148 * sin(3.0 * gamma)

        val latRad = Math.toRadians(latDeg)
        val zenithRad = Math.toRadians(ZENITH_DEG)
        val denom = cos(latRad) * cos(decl)
        if (kotlin.math.abs(denom) < 1e-6) return null

        val cosHa = (cos(zenithRad) / denom) - tan(latRad) * tan(decl)
        if (cosHa < -1.0 || cosHa > 1.0) return null

        val haDeg = Math.toDegrees(acos(cosHa))
        val solarNoonUtcMin = 720.0 - 4.0 * lonDeg - eqTime
        val localOffsetMin = utcOffsetHours * 60.0

        val sunrise = (solarNoonUtcMin - 4.0 * haDeg + localOffsetMin).toInt().coerceIn(0, 1439)
        val sunset = (solarNoonUtcMin + 4.0 * haDeg + localOffsetMin).toInt().coerceIn(0, 1439)
        return if (sunrise < sunset) sunrise to sunset else null
    }
}
