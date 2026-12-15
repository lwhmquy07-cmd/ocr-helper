package com.example.screenocr

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GeminiClient {
    // Kiểm tra tên model còn hoạt động trong Google AI Studio nếu gặp lỗi
    private const val MODEL = "gemini-2.5-flash"

    fun ask(apiKey: String, question: String): String? {
        if (apiKey.isBlank()) return null
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                connectTimeout = 15000
                readTimeout = 60000
            }
            val prompt = "Trả lời ngắn gọn, chính xác bằng tiếng Việt (trừ khi câu hỏi dùng ngôn ngữ khác):\n$question"
            val body = JSONObject().put(
                "contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )
            )
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode !in 200..299) return null
            val response = conn.inputStream.bufferedReader().readText()
            JSONObject(response)
                .getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
                .trim()
        } catch (e: Exception) {
            null
        }
    }
}
