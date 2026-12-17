package com.example.download

import com.example.data.TokenKeystoreManager
import com.example.model.ModelFileSpec
import com.example.model.ModelSpec
import com.example.model.PinnedModelManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class HttpStatusException(val code: Int, override val message: String) : IOException(message)

class HuggingFaceClient(
    private val tokenKeystore: TokenKeystoreManager,
) {
    /**
     * Many mobile carriers advertise broken or blackholed IPv6 routes to CDNs.
     * Preferring IPv4 first while retaining IPv6 fallback prevents silent connection stalls.
     */
    private val ipv4PreferredDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            val ipv4 = addresses.filterIsInstance<Inet4Address>()
            val other = addresses.filterNot { it is Inet4Address }
            return ipv4 + other
        }
    }

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(ipv4PreferredDns)
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val isHfHost = request.url.host.equals("huggingface.co", ignoreCase = true)
            if (!isHfHost) {
                // Never forward Authorization header to redirected CDN hosts
                val stripped = request.newBuilder().removeHeader("Authorization").build()
                chain.proceed(stripped)
            } else {
                val token = runBlocking { tokenKeystore.loadToken() }
                if (!token.isNullOrBlank()) {
                    val authed = request.newBuilder()
                        .header("Authorization", "Bearer $token")
                        .build()
                    chain.proceed(authed)
                } else {
                    chain.proceed(request)
                }
            }
        }
        .build()

    private val metadataClient: OkHttpClient = httpClient.newBuilder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun resolvePinnedManifest(
        spec: ModelSpec,
        preferredCommitSha: String?,
    ): PinnedModelManifest = withContext(Dispatchers.IO) {
        val commitSha = preferredCommitSha?.takeIf { it.isNotBlank() }
            ?: spec.hardcodedCommitSha?.takeIf { it.isNotBlank() }
            ?: fetchLatestCommitSha(spec.apiMetadataUrl)

        val treeHashesAndSizes = fetchTreeMetadata(spec.repoId, commitSha, spec.treeSubPath)
        val cardText = spec.cardPath?.let { path ->
            runCatching { fetchText(spec.resolveUrl(commitSha, path)) }.getOrNull()
        }
        val cardHashes = cardText?.let { parseCardSha256Map(it, spec.files) }.orEmpty()

        val resolvedFiles = spec.files.map { fileSpec ->
            if (fileSpec.sourceRepoId != null) {
                // External helper asset (such as csukuangfj/vad/silero_vad.onnx) already carries its own pinned SHA
                fileSpec
            } else {
                val treeMeta = treeHashesAndSizes[fileSpec.remotePath]
                val sha256 = cardHashes[fileSpec.localFileName]
                    ?: treeMeta?.sha256
                    ?: fileSpec.sha256
                val size = treeMeta?.sizeBytes?.takeIf { it > 0L } ?: fileSpec.approximateSizeBytes
                fileSpec.copy(
                    approximateSizeBytes = size,
                    sha256 = sha256,
                )
            }
        }

        PinnedModelManifest(
            repoId = spec.repoId,
            commitSha = commitSha,
            files = resolvedFiles,
            cardNotes = cardText?.take(1200),
            pinnedAtEpochMs = System.currentTimeMillis(),
        )
    }

    private fun fetchLatestCommitSha(apiUrl: String): String {
        val req = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/json")
            .build()
        metadataClient.newCall(req).execute().use { resp ->
            ensureSuccess(resp, "model metadata")
            val body = resp.body?.string().orEmpty()
            val json = JSONObject(body)
            val sha = json.optString("sha").trim()
            if (sha.isEmpty()) {
                throw IOException("Could not find a commit SHA in the Hugging Face model metadata.")
            }
            return sha
        }
    }

    private data class TreeFileMeta(val sizeBytes: Long, val sha256: String?)

    private fun fetchTreeMetadata(
        repoId: String,
        commitSha: String,
        treeSubPath: String,
    ): Map<String, TreeFileMeta> {
        val cleanSub = treeSubPath.trim().trim('/')
        val url = if (cleanSub.isEmpty()) {
            "https://huggingface.co/api/models/$repoId/tree/$commitSha"
        } else {
            "https://huggingface.co/api/models/$repoId/tree/$commitSha/$cleanSub"
        }
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            metadataClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyMap()
                val arr = JSONArray(resp.body?.string().orEmpty())
                val out = mutableMapOf<String, TreeFileMeta>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val path = obj.optString("path")
                    if (path.isNotBlank()) {
                        val lfs = obj.optJSONObject("lfs")
                        val lfsSize = lfs?.optLong("size", -1L) ?: -1L
                        val size = if (lfsSize > 0L) lfsSize else obj.optLong("size", -1L)
                        val oid = lfs?.optString("oid")?.takeIf { it.length == 64 }
                        out[path] = TreeFileMeta(sizeBytes = size, sha256 = oid)
                    }
                }
                out
            }
        }.getOrDefault(emptyMap())
    }

    private fun fetchText(url: String): String {
        val req = Request.Builder().url(url).build()
        metadataClient.newCall(req).execute().use { resp ->
            ensureSuccess(resp, "model card")
            return resp.body?.string().orEmpty()
        }
    }

    private fun parseCardSha256Map(cardMarkdown: String, files: List<ModelFileSpec>): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val hexRegex = Regex("\\b[a-fA-F0-9]{64}\\b")
        val lines = cardMarkdown.lines()
        for (file in files) {
            val matchingLine = lines.firstOrNull { line ->
                line.contains(file.localFileName, ignoreCase = true) && hexRegex.containsMatchIn(line)
            }
            if (matchingLine != null) {
                hexRegex.find(matchingLine)?.value?.lowercase()?.let { hash ->
                    result[file.localFileName] = hash
                }
            }
        }
        return result
    }

    fun ensureSuccess(response: Response, label: String) {
        if (response.isSuccessful) return
        val code = response.code
        val friendly = when (code) {
            401 -> "Authentication required (HTTP 401) for $label. Add a Hugging Face token in Advanced if this repo is private."
            403 -> "Access denied (HTTP 403) for $label. This repo may be gated or your Hugging Face token may lack access."
            404 -> "File not found (HTTP 404) for $label at the pinned commit. Check the repo path or commit SHA."
            416 -> "Resume range mismatch (HTTP 416) for $label."
            else -> "Hugging Face returned HTTP $code while fetching $label."
        }
        throw HttpStatusException(code, friendly)
    }

    companion object {
        fun friendlyErrorMessage(throwable: Throwable): Pair<String, String> {
            return when (throwable) {
                is HttpStatusException -> when (throwable.code) {
                    401, 403 -> "Access Denied (${throwable.code})" to throwable.message
                    404 -> "Not Found (404)" to throwable.message
                    else -> "Download Error (${throwable.code})" to throwable.message
                }
                is UnknownHostException, is ConnectException ->
                    "Connection Problem" to "Could not reach huggingface.co. Check your Wi-Fi or mobile data and tap Retry."
                is SocketTimeoutException ->
                    "Connection Timed Out" to "Hugging Face took too long to respond. Your partial download is saved — tap Retry to resume."
                is IOException -> {
                    val msg = throwable.message.orEmpty()
                    if (msg.contains("ENOSPC", ignoreCase = true) ||
                        msg.contains("No space left", ignoreCase = true) ||
                        msg.contains("Not enough free storage", ignoreCase = true)
                    ) {
                        "Not Enough Storage" to msg
                    } else {
                        "Download Interrupted" to (msg.ifBlank { "A network or file error interrupted the download. Tap Retry to resume." })
                    }
                }
                else -> "Download Failed" to (throwable.message ?: "Unexpected error occurred.")
            }
        }
    }
}
