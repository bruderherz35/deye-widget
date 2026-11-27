package ua.deyewidget

import org.json.JSONObject

/** One reading of the station. Powers are in watts. */
data class Snapshot(
    val hasData: Boolean = false,
    val pv: Double = 0.0,
    val grid: Double = 0.0,
    /** 1 = buying from grid, -1 = selling to grid, 0 = idle/unknown */
    val gridDir: Int = 0,
    val battery: Double = 0.0,
    /** 1 = discharging, -1 = charging, 0 = idle/unknown */
    val batDir: Int = 0,
    val soc: Double? = null,
    val load: Double = 0.0,
    /** true = no grid, false = grid present, null = unknown */
    val offGrid: Boolean? = null,
    val dataTime: Long = 0L,
    val fetchTime: Long = 0L,
    val error: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("hasData", hasData)
        put("pv", pv)
        put("grid", grid)
        put("gridDir", gridDir)
        put("battery", battery)
        put("batDir", batDir)
        if (soc != null) put("soc", soc)
        put("load", load)
        if (offGrid != null) put("offGrid", offGrid)
        put("dataTime", dataTime)
        put("fetchTime", fetchTime)
        if (error != null) put("error", error)
    }

    companion object {
        fun fromJson(s: String?): Snapshot {
            if (s.isNullOrEmpty()) return Snapshot()
            return try {
                val j = JSONObject(s)
                Snapshot(
                    hasData = j.optBoolean("hasData"),
                    pv = j.optDouble("pv", 0.0),
                    grid = j.optDouble("grid", 0.0),
                    gridDir = j.optInt("gridDir"),
                    battery = j.optDouble("battery", 0.0),
                    batDir = j.optInt("batDir"),
                    soc = if (j.has("soc")) j.optDouble("soc") else null,
                    load = j.optDouble("load", 0.0),
                    offGrid = if (j.has("offGrid")) j.optBoolean("offGrid") else null,
                    dataTime = j.optLong("dataTime"),
                    fetchTime = j.optLong("fetchTime"),
                    error = if (j.has("error")) j.optString("error") else null,
                )
            } catch (e: Exception) {
                Snapshot()
            }
        }
    }
}
