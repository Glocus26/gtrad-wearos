package com.ddc.wear.translate.cloud

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Finds out, without spending any quota, whether the API key may use a service. Returns null
 * when it may, and the reason when it may not.
 */
suspend fun GoogleCloud.check(service: CloudService): CloudError? = try {
    when (service) {
        // Listing languages or voices is free of charge.
        CloudService.TRANSLATION -> get(service, "/language/translate/v2/languages?target=en")
        CloudService.VOICE -> get(service, "/v1/voices?languageCode=en-US")
        // There is nothing free to call here: send a request without audio. Google checks the
        // key and the API before the content, so "bad request" means the door is open.
        CloudService.SPEECH -> post(
            service,
            "/v1/speech:recognize",
            buildJsonObject {
                putJsonObject("config") {
                    put("encoding", "LINEAR16")
                    put("sampleRateHertz", 16000)
                    put("languageCode", "en-US")
                }
                putJsonObject("audio") { put("content", "") }
            },
        )
    }
    null
} catch (e: CloudException) {
    if (service == CloudService.SPEECH && e.error == CloudError.BAD_REQUEST) null else e.error
}
