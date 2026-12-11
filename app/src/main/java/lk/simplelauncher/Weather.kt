package lk.simplelauncher

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** The place the weather cards and the clock card are for. Change these three to move it. */
object Place {
    const val CITY = "Colombo"
    const val LATITUDE = 6.9271
    const val LONGITUDE = 79.8612
}

/** Weather now and for the next days, already turned into the texts the cards show. */
class Weather(
    val temperature: String,
    val feelsLike: String,
    val icon: String,
    val condition: String,
    val sunrise: String,
    val sunset: String,
    val humidity: String,
    val wind: String,
    val pressure: String,
    val uv: String,
    val days: List<Day>,
) {
    class Day(val icon: String, val temperature: String, val date: String)

    companion object {
        /** The answer of the last successful [fetch], kept so the cards are not empty at start. */
        const val PREF = "weather"

        private const val URL_TEXT = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=${Place.LATITUDE}&longitude=${Place.LONGITUDE}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,surface_pressure,weather_code,is_day" +
            "&daily=weather_code,temperature_2m_max,sunrise,sunset,uv_index_max&timezone=auto&forecast_days=6"

        /** Asks open-meteo.com (free, no account). Blocks; call it off the main thread. */
        fun fetch(): String {
            val connection = URL(URL_TEXT).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                if (connection.responseCode != 200) error("weather service answered ${connection.responseCode}")
                return connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }

        fun parse(json: String): Weather {
            val root = JSONObject(json)
            val now = root.getJSONObject("current")
            val daily = root.getJSONObject("daily")
            val night = now.optInt("is_day", 1) == 0
            val code = now.getInt("weather_code")
            val dayLabel = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())

            // Day 0 is today; the forecast list shows the five days after it.
            val days = (1 until daily.getJSONArray("time").length()).map { i ->
                Day(
                    icon = icon(daily.getJSONArray("weather_code").getInt(i), night = false),
                    temperature = "${daily.getJSONArray("temperature_2m_max").getDouble(i).roundToInt()}°C",
                    date = LocalDate.parse(daily.getJSONArray("time").getString(i)).format(dayLabel),
                )
            }
            return Weather(
                temperature = "${now.getDouble("temperature_2m").roundToInt()}°C",
                feelsLike = "${now.getDouble("apparent_temperature").roundToInt()}°C",
                icon = icon(code, night),
                condition = condition(code),
                sunrise = daily.getJSONArray("sunrise").getString(0).substringAfter('T'),
                sunset = daily.getJSONArray("sunset").getString(0).substringAfter('T'),
                humidity = "${now.getInt("relative_humidity_2m")}%",
                wind = "${now.getDouble("wind_speed_10m").roundToInt()} km/h",
                pressure = "${now.getDouble("surface_pressure").roundToInt()} hPa",
                uv = "%.1f".format(daily.getJSONArray("uv_index_max").getDouble(0)),
                days = days,
            )
        }

        /** Weather codes are the WMO ones open-meteo uses. */
        private fun condition(code: Int) = when (code) {
            0 -> "Clear"
            1 -> "Mostly clear"
            2 -> "Partly cloudy"
            3 -> "Cloudy"
            45, 48 -> "Fog"
            in 51..57 -> "Drizzle"
            in 61..67 -> "Rain"
            in 71..77, 85, 86 -> "Snow"
            in 80..82 -> "Showers"
            in 95..99 -> "Thunderstorm"
            else -> ""
        }

        private fun icon(code: Int, night: Boolean) = when (code) {
            0 -> if (night) "🌙" else "☀️"
            1 -> if (night) "🌙" else "🌤️"
            2 -> if (night) "☁️" else "⛅"
            3 -> "☁️"
            45, 48 -> "🌫️"
            in 51..57 -> "🌦️"
            in 61..67, in 80..82 -> "🌧️"
            in 71..77, 85, 86 -> "❄️"
            in 95..99 -> "⛈️"
            else -> "☁️"
        }
    }
}
