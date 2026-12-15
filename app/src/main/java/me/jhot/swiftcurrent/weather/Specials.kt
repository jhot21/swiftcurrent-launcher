package me.jhot.swiftcurrent.weather

const val HOT_HEAT_INDEX_C = 37.8
const val COLD_WIND_CHILL_C = -12.2
const val WIND_SUSTAINED_KMH = 40.0
const val WIND_GUST_KMH = 56.0

private val SKY_CONDITIONS = setOf(
    Condition.CLEAR_DAY,
    Condition.CLEAR_NIGHT,
    Condition.PARTLY_CLOUDY_DAY,
    Condition.PARTLY_CLOUDY_NIGHT,
    Condition.CLOUDY,
)

fun deriveSpecials(base: Condition, feelsLikeC: Double?, windKmh: Double?, gustKmh: Double?): Condition {
    if (base !in SKY_CONDITIONS) return base
    if (feelsLikeC != null) {
        if (feelsLikeC >= HOT_HEAT_INDEX_C) return Condition.HOT
        if (feelsLikeC <= COLD_WIND_CHILL_C) return Condition.COLD
    }
    if ((windKmh != null && windKmh >= WIND_SUSTAINED_KMH) || (gustKmh != null && gustKmh >= WIND_GUST_KMH)) {
        return Condition.WIND
    }
    return base
}
