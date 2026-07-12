package fi.okko.training_calculator.sync

import fi.okko.training_calculator.settings.SyncSettingsStore
import org.json.JSONArray
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class RemotePhoto(val id: Long, val takenAt: Long, val sizeBytes: Long)

/**
 * Client for the photos binary API (photos live outside the sync document).
 * Mirrors RestApiSyncService's connection conventions: Bearer auth, 30 s
 * timeouts, 401 mapped to "Login required.".
 */
class PhotosApiClient(private val syncSettingsStore: SyncSettingsStore) {

    fun isConfigured(): Boolean =
        syncSettingsStore.getRestApiUrl().trim().isNotEmpty() &&
            syncSettingsStore.getAuthToken().trim().isNotEmpty()

    fun list(): Result<List<RemotePhoto>> {
        val config = config() ?: return notConfigured()
        return try {
            val connection = openConnection(config, PHOTOS_PATH, "GET")
            when (val code = connection.responseCode) {
                in 200..299 -> {
                    val body = BufferedReader(InputStreamReader(connection.inputStream)).readText()
                    val arr = JSONArray(body)
                    Result.success((0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        RemotePhoto(
                            id = o.getLong("id"),
                            takenAt = o.optLong("taken_at", 0),
                            sizeBytes = o.optLong("size_bytes", 0)
                        )
                    })
                }
                401 -> Result.failure(Exception(RestApiSyncService.LOGIN_REQUIRED_MESSAGE))
                else -> Result.failure(Exception("HTTP $code"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun upload(takenAtMillis: Long, file: File): Result<RemotePhoto> {
        val config = config() ?: return notConfigured()
        return try {
            val boundary = "----tc${System.currentTimeMillis()}"
            val connection = openConnection(config, PHOTOS_PATH, "POST")
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            connection.doOutput = true
            connection.setChunkedStreamingMode(0)
            connection.outputStream.use { out ->
                fun writeText(text: String) = out.write(text.toByteArray(Charsets.UTF_8))
                writeText("--$boundary\r\n")
                writeText("Content-Disposition: form-data; name=\"taken_at\"\r\n\r\n")
                writeText("$takenAtMillis\r\n")
                writeText("--$boundary\r\n")
                writeText("Content-Disposition: form-data; name=\"file\"; filename=\"${file.name}\"\r\n")
                writeText("Content-Type: image/jpeg\r\n\r\n")
                file.inputStream().use { it.copyTo(out) }
                writeText("\r\n--$boundary--\r\n")
            }
            when (val code = connection.responseCode) {
                in 200..299 -> {
                    val body = BufferedReader(InputStreamReader(connection.inputStream)).readText()
                    val o = org.json.JSONObject(body)
                    Result.success(
                        RemotePhoto(
                            id = o.getLong("id"),
                            takenAt = o.optLong("taken_at", takenAtMillis),
                            sizeBytes = o.optLong("size_bytes", file.length())
                        )
                    )
                }
                401 -> Result.failure(Exception(RestApiSyncService.LOGIN_REQUIRED_MESSAGE))
                else -> Result.failure(Exception("HTTP $code"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun download(id: Long, dest: File): Result<Unit> {
        val config = config() ?: return notConfigured()
        return try {
            val connection = openConnection(config, "$PHOTOS_PATH/$id", "GET")
            when (val code = connection.responseCode) {
                in 200..299 -> {
                    val temp = File(dest.parentFile, "${dest.name}.part")
                    connection.inputStream.use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (!temp.renameTo(dest)) {
                        temp.copyTo(dest, overwrite = true)
                        temp.delete()
                    }
                    Result.success(Unit)
                }
                401 -> Result.failure(Exception(RestApiSyncService.LOGIN_REQUIRED_MESSAGE))
                else -> Result.failure(Exception("HTTP $code"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun delete(id: Long): Result<Unit> {
        val config = config() ?: return notConfigured()
        return try {
            val connection = openConnection(config, "$PHOTOS_PATH/$id", "DELETE")
            when (val code = connection.responseCode) {
                in 200..299 -> Result.success(Unit)
                // A photo already gone on the server counts as deleted.
                404 -> Result.success(Unit)
                401 -> Result.failure(Exception(RestApiSyncService.LOGIN_REQUIRED_MESSAGE))
                else -> Result.failure(Exception("HTTP $code"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private data class PhotosConfig(val baseUrl: String, val token: String)

    private fun config(): PhotosConfig? {
        val baseUrl = syncSettingsStore.getRestApiUrl().trim()
        val token = syncSettingsStore.getAuthToken().trim()
        if (baseUrl.isEmpty() || token.isEmpty()) return null
        return PhotosConfig(baseUrl, token)
    }

    private fun <T> notConfigured(): Result<T> = Result.failure(Exception("Not configured"))

    private fun openConnection(config: PhotosConfig, path: String, method: String): HttpURLConnection {
        val url = config.baseUrl.trimEnd('/') + path
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.setRequestProperty("Authorization", "Bearer ${config.token}")
        connection.connectTimeout = 30_000
        connection.readTimeout = 60_000
        return connection
    }

    companion object {
        const val PHOTOS_PATH = "/api/photos"
    }
}
