package app.saathi

import app.saathi.guide.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal object GuideApi {
    fun next(goal: String, history: List<String>, screen: Screen): Advice {
        val controls = JSONArray()
        screen.controls.forEach { c ->
            controls.put(JSONObject().put("id", c.id).put("label", c.label)
                .put("role", c.role).put("actionable", c.actionable).put("states", JSONArray(c.states)))
        }
        val payload = JSONObject().put("goal", goal).put("context", JSONArray(history))
            .put("supportsSignInHandoff", true)
            .put("screen", JSONObject().put("surface", screen.surface).put("headings", JSONArray(screen.headings))
                .put("controls", controls).put("scrollable", screen.scrollable)
                .put("scrollGestures", screen.scrollGestures?.let { JSONArray(it.map(Gesture::name)) }))
        val connection = URL("http://127.0.0.1:8765/step").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 4000
            connection.readTimeout = 25000
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            check(connection.responseCode == 200) { "Guide service unavailable" }
            val json = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            return Advice(AdviceKind.valueOf(json.getString("kind")),
                if (json.isNull("targetId")) null else json.getString("targetId"), json.getString("message"),
                if (json.isNull("gesture")) null else Gesture.valueOf(json.getString("gesture")))
        } finally {
            connection.disconnect()
        }
    }
}
