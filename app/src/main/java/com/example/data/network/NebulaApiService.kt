package com.example.data.network

import android.util.Log
import com.example.data.model.AnalyzedImageItem
import com.example.data.security.EncryptedVault
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.TlsVersion
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query
import java.net.URI
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class NebulaVersionDto(
    val version: String = "3.2",
    val apiVersion: String = "v2"
)

@JsonClass(generateAdapter = true)
data class NebulaSystemReadyDto(
    val engineReady: Boolean = false,
    val ffmpegReady: Boolean = false,
    val pythonReady: Boolean = false,
    val diskFreeGb: Double = 0.0,
    val loadPercent: Int = 0
)

@JsonClass(generateAdapter = true)
data class NebulaJobPreviewDto(
    val title: String? = null,
    val thumbnail: String? = null,
    val durationSeconds: Int? = null
)

@JsonClass(generateAdapter = true)
data class NebulaPairRequest(
    val pairingCode: String,
    val deviceName: String,
    val deviceModel: String
)

@JsonClass(generateAdapter = true)
data class NebulaPairResponse(
    val pairingToken: String? = null,
    val serverName: String? = null,
    val version: String? = null
)

@JsonClass(generateAdapter = true)
data class NebulaJobCreateRequest(
    val url: String,
    val format: String,
    val qualityPreset: String,
    val priority: String,
    val extractVocals: Boolean,
    val fastMode: Boolean,
    val audioKbps: Int
)

@JsonClass(generateAdapter = true)
data class NebulaJobCreateResponse(
    val jobId: String? = null,
    val status: String? = null
)

@JsonClass(generateAdapter = true)
data class NebulaCookiesRequest(
    val netscapeCookies: String
)

@JsonClass(generateAdapter = true)
data class NebulaLicenseRequest(
    val licenseKey: String
)

@JsonClass(generateAdapter = true)
data class NebulaLicenseResponse(
    val valid: Boolean = false,
    val mappedPlan: String = "PERSONAL"
)

@JsonClass(generateAdapter = true)
data class NebulaImagesAnalyzeResponse(
    val images: List<NebulaImageDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class NebulaImageDto(
    val url: String,
    val alt: String = ""
)

interface NebulaRetrofitApi {
    @GET("api/v1/version")
    suspend fun getVersion(): NebulaVersionDto

    @GET("api/v1/system/ready")
    suspend fun getSystemReady(): NebulaSystemReadyDto

    @GET("api/v1/jobs/preview")
    suspend fun previewJob(@Query("url") url: String): NebulaJobPreviewDto

    @POST("api/v1/pairing")
    suspend fun pairDevice(@Body body: NebulaPairRequest): NebulaPairResponse

    @POST("api/v1/jobs")
    suspend fun createJob(
        @Header("Authorization") bearer: String,
        @Body body: NebulaJobCreateRequest
    ): NebulaJobCreateResponse

    @POST("api/v1/system/cookies")
    suspend fun pushCookies(
        @Header("Authorization") bearer: String,
        @Body body: NebulaCookiesRequest
    )

    @POST("api/v1/setup/license")
    suspend fun verifyLicense(@Body body: NebulaLicenseRequest): NebulaLicenseResponse

    @GET("api/v1/images/analyze")
    suspend fun analyzeImages(@Query("url") pageUrl: String): NebulaImagesAnalyzeResponse
}

/**
 * TLS 1.2+ hardened OkHttp + Retrofit client for Nebula /api/v1 and /api/v2 endpoints,
 * plus direct HTTPS HTML image scraping for the Image Extractor when no local Nebula daemon
 * is attached.
 */
class NebulaApiClient {

    private val tlsSpec = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
        .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
        .build()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionSpecs(listOf(tlsSpec))
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .addInterceptor(
            HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            }
        )
        .build()

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private fun apiFor(baseUrl: String): NebulaRetrofitApi? {
        val validUrl = EncryptedVault.validateEnterpriseHttpsUrl(baseUrl, allowPrivateLanServer = true)
            ?: return null
        val normalized = if (validUrl.endsWith("/")) validUrl else "$validUrl/"
        return Retrofit.Builder()
            .baseUrl(normalized)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(NebulaRetrofitApi::class.java)
    }

    suspend fun checkServerHealth(serverUrl: String): Result<NebulaSystemReadyDto> =
        withContext(Dispatchers.IO) {
            try {
                val api = apiFor(serverUrl)
                    ?: return@withContext Result.failure(IllegalArgumentException("Server URL must use HTTPS (TLS 1.2+)"))
                val ready = api.getSystemReady()
                Result.success(ready)
            } catch (e: Exception) {
                Log.w(TAG, "Live Nebula health check unreachable for $serverUrl: ${e.message}")
                Result.failure(e)
            }
        }

    suspend fun pairWithNebulaServer(
        serverUrl: String,
        pairingCode: String,
        deviceName: String,
        deviceModel: String
    ): Result<NebulaPairResponse> = withContext(Dispatchers.IO) {
        try {
            val api = apiFor(serverUrl)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid HTTPS server URL"))
            Result.success(api.pairDevice(NebulaPairRequest(pairingCode, deviceName, deviceModel)))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pushCookiesToServer(
        serverUrl: String,
        token: String,
        netscapeCookies: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val api = apiFor(serverUrl)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid HTTPS server URL"))
            api.pushCookies("Bearer $token", NebulaCookiesRequest(netscapeCookies))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Extracts image URLs from an HTTPS page either via the paired Nebula server (/api/v1/images/analyze)
     * or by fetching the HTTPS page directly and parsing og:image / <img src>.
     */
    suspend fun analyzeImagesFromPage(
        pageUrl: String,
        pairedServerUrl: String? = null
    ): Result<List<AnalyzedImageItem>> = withContext(Dispatchers.IO) {
        val safePageUrl = EncryptedVault.validateEnterpriseHttpsUrl(pageUrl, allowPrivateLanServer = false)
            ?: return@withContext Result.failure(IllegalArgumentException("Only public HTTPS URLs are permitted (SSRF protection)."))

        if (!pairedServerUrl.isNullOrBlank()) {
            try {
                val api = apiFor(pairedServerUrl)
                if (api != null) {
                    val res = api.analyzeImages(safePageUrl)
                    if (res.images.isNotEmpty()) {
                        return@withContext Result.success(
                            res.images.map { AnalyzedImageItem(url = it.url, alt = it.alt.ifBlank { "Image" }) }
                        )
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Nebula server image endpoint unavailable, falling back to direct HTTPS fetch: ${e.message}")
            }
        }

        try {
            val request = Request.Builder()
                .url(safePageUrl)
                .header("User-Agent", "Tanzeel-Enterprise/3.3")
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.code} fetching page"))
                }
                val html = response.body?.string().orEmpty().take(500_000)
                val extracted = extractImagesFromHtml(safePageUrl, html)
                Result.success(extracted)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun extractImagesFromHtml(basePageUrl: String, html: String): List<AnalyzedImageItem> {
        val baseUri = URI(basePageUrl)
        val results = linkedMapOf<String, AnalyzedImageItem>()

        val ogRegex = Regex(
            """<meta[^>]+(?:property|name)=["'](?:og:image|twitter:image)["'][^>]+content=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        ogRegex.findAll(html).forEach { match ->
            resolveHttps(baseUri, match.groupValues[1])?.let { resolved ->
                results.putIfAbsent(resolved, AnalyzedImageItem(url = resolved, alt = "Featured Page Image"))
            }
        }

        val imgRegex = Regex(
            """<img[^>]+src=["']([^"']+)["'](?:[^>]*alt=["']([^"']*)["'])?""",
            RegexOption.IGNORE_CASE
        )
        imgRegex.findAll(html).take(40).forEach { match ->
            val rawSrc = match.groupValues[1]
            if (!rawSrc.startsWith("data:", ignoreCase = true)) {
                resolveHttps(baseUri, rawSrc)?.let { resolved ->
                    val alt = match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() } ?: "Extracted Image"
                    results.putIfAbsent(resolved, AnalyzedImageItem(url = resolved, alt = alt))
                }
            }
        }

        return results.values.take(24)
    }

    private fun resolveHttps(baseUri: URI, candidate: String): String? {
        return try {
            val resolved = baseUri.resolve(candidate.trim()).toString()
            EncryptedVault.validateEnterpriseHttpsUrl(resolved, allowPrivateLanServer = false)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val TAG = "NebulaApiClient"
    }
}
