package com.dockit.app.pdf

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Minimal client for the CloudConvert v2 API: upload -> convert to PDF -> download.
 * Used only when the user turns on "High quality (online)" and has saved an API key.
 */
class CloudConvertClient(private val apiKey: String) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val api = "https://api.cloudconvert.com/v2"
    private val json = "application/json".toMediaType()

    suspend fun convertToPdf(bytes: ByteArray, fileName: String, out: File) = withContext(Dispatchers.IO) {
        // 1. Create the job
        val job = JSONObject().put("tasks", JSONObject()
            .put("upload", JSONObject().put("operation", "import/upload"))
            .put("convert", JSONObject().put("operation", "convert").put("input", "upload").put("output_format", "pdf"))
            .put("export", JSONObject().put("operation", "export/url").put("input", "convert")))
        val created = call(Request.Builder().url("$api/jobs").post(job.toString().toRequestBody(json)))
        val data = created.getJSONObject("data")
        val jobId = data.getString("id")
        val tasks = data.getJSONArray("tasks")
        val upload = (0 until tasks.length()).map { tasks.getJSONObject(it) }.first { it.optString("name") == "upload" }
        val form = upload.getJSONObject("result").getJSONObject("form")

        // 2. Upload the file to the pre-signed form
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
        val params = form.getJSONObject("parameters")
        params.keys().forEach { k -> multipart.addFormDataPart(k, params.getString(k)) }
        multipart.addFormDataPart("file", fileName, bytes.toRequestBody("application/octet-stream".toMediaType()))
        http.newCall(Request.Builder().url(form.getString("url")).post(multipart.build()).build()).execute().use {
            if (!it.isSuccessful) throw IOException("Upload failed (${it.code})")
        }

        // 3. Poll until finished (max ~5 minutes)
        var url: String? = null
        for (i in 0 until 150) {
            delay(2000)
            val status = call(Request.Builder().url("$api/jobs/$jobId").get()).getJSONObject("data")
            when (status.getString("status")) {
                "finished" -> {
                    val all = status.getJSONArray("tasks")
                    val export = (0 until all.length()).map { all.getJSONObject(it) }.first { it.optString("name") == "export" }
                    url = export.getJSONObject("result").getJSONArray("files").getJSONObject(0).getString("url")
                    break
                }
                "error" -> {
                    val all = status.getJSONArray("tasks")
                    val msg = (0 until all.length()).map { all.getJSONObject(it) }
                        .firstOrNull { it.optString("status") == "error" }?.optString("message")
                    throw IOException("CloudConvert: ${msg ?: "conversion failed"}")
                }
            }
        }
        val downloadUrl = url ?: throw IOException("CloudConvert timed out")

        // 4. Download the PDF
        http.newCall(Request.Builder().url(downloadUrl).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Download failed (${resp.code})")
            out.outputStream().use { os -> resp.body!!.byteStream().copyTo(os) }
        }
    }

    private fun call(builder: Request.Builder): JSONObject {
        val req = builder.header("Authorization", "Bearer $apiKey").build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching { JSONObject(body).optString("message") }.getOrNull()
                throw IOException("CloudConvert error ${resp.code}: ${msg ?: body.take(200)}")
            }
            return JSONObject(body)
        }
    }
}
