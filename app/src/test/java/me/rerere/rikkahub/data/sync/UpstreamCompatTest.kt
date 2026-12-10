package me.rerere.rikkahub.data.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UpstreamCompatTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun sanitizeSettingsJsonStripsDecisionModelsAndKairosOnlyKeys() {
        val raw = """
            {
              "init": false,
              "vectorStorageEnabled": true,
              "personas": [{"id": "p1"}],
              "providers": [
                {
                  "type": "google",
                  "id": "g1",
                  "models": [
                    {"modelId": "gemini-4-hydrogen", "type": "CHAT"},
                    {"modelId": "gemini-decision-1", "type": "DECISION"},
                    {"modelId": "gemini-embedding-001", "type": "EMBEDDING"}
                  ]
                }
              ]
            }
        """.trimIndent()

        val sanitized = UpstreamCompat.sanitizeSettingsJson(raw, json)
        val root = json.parseToJsonElement(sanitized).jsonObject

        assertFalse(root.containsKey("vectorStorageEnabled"))
        assertFalse(root.containsKey("personas"))
        val models = root["providers"]!!.jsonArray.single().jsonObject["models"]!!.jsonArray
        assertEquals(
            listOf("gemini-4-hydrogen", "gemini-embedding-001"),
            models.map { it.jsonObject["modelId"]!!.jsonPrimitive.content },
        )
    }
}
