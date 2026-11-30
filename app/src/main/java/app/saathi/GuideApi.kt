package app.saathi

import app.saathi.guide.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal object GuideApi {
    private const val BACKEND_URL = "https://saathi-demo-api.vercel.app"

    private fun connection(path: String) = (URL("$BACKEND_URL/$path").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        instanceFollowRedirects = false
        connectTimeout = 10000
        doOutput = true
    }

    private fun payload(goal: String, history: List<String>, screen: Screen, route: JSONObject?, confirmed: List<String>, screenshot: String?): JSONObject {
        val controls = JSONArray()
        screen.controls.forEach { c ->
            controls.put(JSONObject().put("id", c.id).put("label", c.label)
                .put("role", c.role).put("actionable", c.actionable).put("states", JSONArray(c.states)))
        }
        return JSONObject().put("screenshot", screenshot).put("language", SaathiLanguage.code).put("route", route).put("confirmed", JSONArray(confirmed)).put("goal", goal).put("context", JSONArray(history))
            .put("supportsSignInHandoff", true)
            .put("screen", JSONObject().put("surface", screen.surface).put("headings", JSONArray(screen.headings))
                .put("controls", controls).put("scrollable", screen.scrollable)
                .put("scrollGestures", screen.scrollGestures?.let { JSONArray(it.map(Gesture::name)) }))
    }

    fun plan(goal: String, history: List<String>, screen: Screen, route: JSONObject?, confirmed: List<String>,
             guideId: String, passId: String, reason: String, continuation: String?, screenshot: String?): JSONObject {
        val body = payload(goal, history, screen, route, confirmed, screenshot)
            .put("guideId", guideId).put("passId", passId).put("reason", reason)
            .put("phase", if (continuation == null) "draft" else "research")
            .put("continuation", continuation)
        return post("plan", body, 120000)
    }

    fun next(goal: String, history: List<String>, screen: Screen, route: JSONObject, confirmed: List<String>, screenshot: String?): Advice {
        val json = post("step", payload(goal, history, screen, route, confirmed, screenshot), 25000)
        val milestones = json.optJSONArray("confirmed") ?: JSONArray()
        val sources = json.optJSONArray("sources") ?: JSONArray()
        return Advice(AdviceKind.valueOf(json.getString("kind")),
            if (json.isNull("targetId")) null else json.getString("targetId"), json.getString("message"),
            if (json.isNull("gesture")) null else Gesture.valueOf(json.getString("gesture")),
            json.optBoolean("replan"), List(milestones.length()) { milestones.getString(it) },
            List(sources.length()) { sources.getJSONObject(it).let { s -> Source(s.getString("title"), s.getString("url")) } },
            json.optBoolean("confirmingCompletion"))
    }

    private fun post(path: String, payload: JSONObject, timeout: Int): JSONObject {
        return post(path, payload.toString().toByteArray(Charsets.UTF_8), "application/json", timeout)
    }

    data class VoiceTurn(val kind: String, val text: String, val audio: ByteArray? = null, val heard: String = text)

    fun openLiveCall(sdp: String): String = post("realtime-call",
        JSONObject().put("sdp", sdp).put("language", SaathiLanguage.code), 30000).getString("sdp")

    fun intent(goal: String, step: Advice?, text: String): JSONObject = post("guide-intent",
        JSONObject().put("language", SaathiLanguage.code).put("goal", goal).put("instruction", step?.message.orEmpty())
            .put("finalQuestion", step?.confirmingCompletion == true).put("text", text.take(400)), 30000)

    fun speechConnection() = connection("speech")

    fun speech(connection: HttpURLConnection, message: String): ByteArray {
        val body = JSONObject().put("text", message).put("language", SaathiLanguage.code).toString().toByteArray(Charsets.UTF_8)
        try {
            connection.readTimeout = 30000
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            check(connection.responseCode == 200)
            return connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(out.size() + count <= 2880000)
                    out.write(buffer, 0, count)
                }
                check(out.size() >= 2 && out.size() % 2 == 0)
                out.toByteArray()
            }
        } finally { connection.disconnect() }
    }

    fun question(goal: String, history: List<String>, screen: Screen, route: JSONObject?, confirmed: List<String>,
                 instruction: String, question: String, discussion: List<String>, screenshot: String?): String {
        val body = payload(goal, history, screen, route, confirmed, screenshot)
            .put("instruction", instruction).put("question", question).put("discussion", JSONArray(discussion))
        return post("question", body, 25000).getString("answer")
    }

    private fun post(path: String, bytes: ByteArray, type: String, timeout: Int): JSONObject {
        val connection = connection(path)
        try {
            connection.readTimeout = timeout
            connection.setRequestProperty("Content-Type", type)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            check(connection.responseCode == 200) { "Guide service unavailable" }
            return connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            connection.disconnect()
        }
    }
}
