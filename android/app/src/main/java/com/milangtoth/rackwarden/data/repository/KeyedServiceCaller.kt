package com.milangtoth.rackwarden.data.repository

import com.milangtoth.rackwarden.data.remote.TlsClientSelector
import com.milangtoth.rackwarden.domain.model.ServiceInstance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** A failed reply from a service, with its status code. */
class ServiceHttpException(val code: Int, message: String) : IOException("$code: $message")

/**
 * Calls a service that signs requests with an API key header, trying its address and then its
 * fallback address, as Jellyfin and Immich need.
 */
class KeyedServiceCaller(
    private val instances: ServiceInstancesRepository,
    private val clients: TlsClientSelector,
    private val keyHeader: String
) {
    suspend fun instance(id: String): ServiceInstance =
        instances.getInstance(id) ?: throw IllegalArgumentException("Instance not found")

    suspend fun get(instanceId: String, path: String): String = send(instance(instanceId), path, "GET", null)

    suspend fun send(instanceId: String, path: String, method: String, json: String? = null): String =
        send(instance(instanceId), path, method, json)

    /** Checks an address and key before they are saved. */
    suspend fun validate(url: String, fallbackUrl: String?, apiKey: String, allowSelfSigned: Boolean, path: String) {
        call(listOfNotNull(url, fallbackUrl), null, apiKey, allowSelfSigned, path, "GET", null)
    }

    private suspend fun send(instance: ServiceInstance, path: String, method: String, json: String?): String =
        call(listOfNotNull(instance.url, instance.fallbackUrl), instance.id, instance.apiKey.orEmpty(), instance.allowSelfSigned, path, method, json)

    private suspend fun call(
        bases: List<String>, instanceId: String?, apiKey: String, allowSelfSigned: Boolean,
        path: String, method: String, json: String?
    ): String = withContext(Dispatchers.IO) {
        var firstError: IOException? = null
        for (base in bases.map(::cleanUrl).filter { it.isNotEmpty() }.distinct()) {
            try {
                val body = when {
                    json != null -> json.toRequestBody("application/json".toMediaType())
                    method == "GET" -> null
                    else -> ByteArray(0).toRequestBody(null)
                }
                val request = Request.Builder().url(base + path)
                    .header("Accept", "application/json")
                    .header(keyHeader, apiKey.trim())
                    // Routing by instance would undo the cleaned address, so only the proxy is told about it.
                    .header("X-Rackwarden-Bypass", "true")
                    .method(method, body)
                instanceId?.let { request.header("X-Rackwarden-Instance-Id", it) }
                clients.forAllowSelfSigned(allowSelfSigned).newCall(request.build()).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (response.isSuccessful) return@withContext text
                    // A refusal is the same from either address.
                    throw ServiceHttpException(response.code, response.message)
                }
            } catch (error: ServiceHttpException) {
                throw error
            } catch (error: IOException) {
                if (firstError == null) firstError = error
            }
        }
        throw firstError ?: IOException("No address")
    }

    companion object {
        fun cleanUrl(value: String): String = value.trim().trimEnd('/')
    }
}
