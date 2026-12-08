package com.futureink.teslashortcuts.tesla

import android.net.Uri
import android.util.Base64
import com.futureink.teslashortcuts.data.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

open class TeslaApiException(message: String, val httpCode: Int = 0) : Exception(message)
class VehicleOfflineException : TeslaApiException("The car is asleep or offline")
class NotSignedInException : TeslaApiException("Not signed in to Tesla. Open the app and sign in.")

data class VehicleSummary(val vin: String, val name: String, val state: String)

/**
 * Tesla OAuth + Fleet API client.
 *
 * Endpoints: https://developer.tesla.com/docs/fleet-api
 */
class TeslaClient(private val settings: AppSettings) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val refreshLock = Mutex()

    // ---------------------------------------------------------------- OAuth

    fun authorizeUrl(state: String): String = Uri.parse(AUTHORIZE_URL).buildUpon()
        .appendQueryParameter("response_type", "code")
        .appendQueryParameter("client_id", settings.clientId)
        .appendQueryParameter("redirect_uri", settings.redirectUri)
        .appendQueryParameter("scope", USER_SCOPES)
        .appendQueryParameter("state", state)
        .appendQueryParameter("prompt_missing_scopes", "true")
        .build().toString()

    suspend fun exchangeCode(code: String) {
        val body = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", settings.clientId)
            .add("client_secret", settings.clientSecret)
            .add("code", code)
            .add("audience", "https://${settings.region.fleetHost}")
            .add("redirect_uri", settings.redirectUri)
            .build()
        storeTokens(postToken(body))
        settings.fleetHost = settings.region.fleetHost
    }

    private suspend fun refresh() {
        val refresh = settings.refreshToken ?: throw NotSignedInException()
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", settings.clientId)
            .add("refresh_token", refresh)
            .build()
        storeTokens(postToken(body))
    }

    private fun storeTokens(obj: JsonObject) {
        val access = obj["access_token"]?.jsonPrimitive?.contentOrNull
            ?: throw TeslaApiException("Tesla did not return an access token: $obj")
        settings.accessToken = access
        obj["refresh_token"]?.jsonPrimitive?.contentOrNull?.let { settings.refreshToken = it }
        val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600
        settings.accessTokenExpiresAt = System.currentTimeMillis() + expiresIn * 1000
    }

    private suspend fun postToken(body: FormBody): JsonObject = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(TOKEN_URL).post(body).build()
        http.newCall(request).execute().use { rsp ->
            val text = rsp.body?.string().orEmpty()
            if (!rsp.isSuccessful) {
                if (rsp.code in 400..401 && text.contains("invalid_grant")) {
                    settings.signOut()
                    throw NotSignedInException()
                }
                throw TeslaApiException("Tesla sign-in failed (${rsp.code}): ${text.take(300)}", rsp.code)
            }
            json.parseToJsonElement(text).jsonObject
        }
    }

    private suspend fun validAccessToken(): String = refreshLock.withLock {
        val token = settings.accessToken
        if (token != null && System.currentTimeMillis() < settings.accessTokenExpiresAt - 60_000) return token
        refresh()
        settings.accessToken ?: throw NotSignedInException()
    }

    // ------------------------------------------------- Partner registration

    /** Registers the developer domain (and its hosted public key) with Tesla for this region. */
    suspend fun registerDomain() {
        val tokenBody = FormBody.Builder()
            .add("grant_type", "client_credentials")
            .add("client_id", settings.clientId)
            .add("client_secret", settings.clientSecret)
            .add("scope", "openid vehicle_device_data vehicle_cmds vehicle_charging_cmds")
            .add("audience", "https://${settings.region.fleetHost}")
            .build()
        val partnerToken = postToken(tokenBody)["access_token"]?.jsonPrimitive?.contentOrNull
            ?: throw TeslaApiException("Tesla did not return a partner token")
        val payload = buildJsonObject { put("domain", settings.domain) }.toString()
        rawCall("POST", "https://${settings.region.fleetHost}/api/1/partner_accounts", "Bearer $partnerToken", payload)
        settings.domainRegistered = true
    }

    // -------------------------------------------------------------- Fleet API

    suspend fun listVehicles(): List<VehicleSummary> {
        val obj = call("GET", "/api/1/vehicles")
        return obj["response"]!!.jsonArray.map {
            val v = it.jsonObject
            VehicleSummary(
                vin = v["vin"]!!.jsonPrimitive.content,
                name = v["display_name"]?.jsonPrimitive?.contentOrNull?.takeIf { n -> n.isNotBlank() } ?: "Tesla",
                state = v["state"]?.jsonPrimitive?.contentOrNull ?: "unknown",
            )
        }
    }

    suspend fun vehicleState(vin: String): String =
        call("GET", "/api/1/vehicles/$vin")["response"]?.jsonObject?.get("state")?.jsonPrimitive?.contentOrNull ?: "unknown"

    suspend fun wakeUp(vin: String): String =
        call("POST", "/api/1/vehicles/$vin/wake_up", "")["response"]?.jsonObject?.get("state")?.jsonPrimitive?.contentOrNull ?: "unknown"

    /** Sends an encoded RoutableMessage and returns the vehicle's encoded reply. */
    suspend fun signedCommand(vin: String, routableMessage: ByteArray): ByteArray {
        val payload = buildJsonObject {
            put("routable_message", Base64.encodeToString(routableMessage, Base64.NO_WRAP))
        }.toString()
        val obj = call("POST", "/api/1/vehicles/$vin/signed_command", payload)
        val encoded = obj["response"]?.jsonPrimitive?.contentOrNull
            ?: throw TeslaApiException("Unexpected response from Tesla: ${obj.toString().take(300)}")
        return Base64.decode(encoded, Base64.DEFAULT)
    }

    private suspend fun call(method: String, path: String, jsonBody: String? = null): JsonObject {
        var attempt = 0
        while (true) {
            attempt++
            val token = validAccessToken()
            try {
                return rawCall(method, "https://${settings.fleetHost}$path", "Bearer $token", jsonBody)
            } catch (e: TeslaApiException) {
                if (e.httpCode == 401 && attempt == 1) {
                    settings.accessTokenExpiresAt = 0 // force refresh and retry once
                    continue
                }
                if (e.httpCode == 421 && attempt <= 2) {
                    val host = Regex("use base URL: https://([-a-z0-9.]+)").find(e.message.orEmpty())?.groupValues?.get(1)
                    if (host != null && host.endsWith(".tesla.com")) {
                        settings.fleetHost = host
                        continue
                    }
                }
                throw e
            }
        }
    }

    private suspend fun rawCall(method: String, url: String, auth: String, jsonBody: String?): JsonObject =
        withContext(Dispatchers.IO) {
            val body = jsonBody?.toRequestBody("application/json".toMediaType())
            val request = Request.Builder().url(url)
                .header("Authorization", auth)
                .header("Accept", "application/json")
                .method(method, if (method == "GET") null else (body ?: "".toRequestBody()))
                .build()
            http.newCall(request).execute().use { rsp ->
                val text = rsp.body?.string().orEmpty()
                when {
                    rsp.isSuccessful -> json.parseToJsonElement(text.ifBlank { "{}" }).jsonObject
                    rsp.code == 408 || rsp.code == 503 && text.contains("offline", ignoreCase = true) ->
                        throw VehicleOfflineException()
                    else -> throw TeslaApiException(describeError(rsp.code, text), rsp.code)
                }
            }
        }

    private fun describeError(code: Int, body: String): String {
        val detail = try {
            val o = json.parseToJsonElement(body).jsonObject
            listOfNotNull(o["error"]?.jsonPrimitive?.contentOrNull, o["error_description"]?.jsonPrimitive?.contentOrNull)
                .filter { it.isNotBlank() }.joinToString(": ")
        } catch (e: Exception) {
            body.take(300)
        }
        val hint = when (code) {
            401 -> "Sign-in expired. "
            403 -> "Tesla refused the request (check the app's scopes / billing on developer.tesla.com). "
            412 -> "Your domain isn't registered with Tesla in this region yet. "
            429 -> "Too many requests; Tesla is rate limiting. "
            else -> ""
        }
        return "$hint(HTTP $code) $detail".trim()
    }

    companion object {
        const val AUTHORIZE_URL = "https://auth.tesla.com/oauth2/v3/authorize"
        const val TOKEN_URL = "https://fleet-auth.prd.vn.cloud.tesla.com/oauth2/v3/token"
        const val USER_SCOPES = "openid offline_access vehicle_device_data vehicle_cmds vehicle_charging_cmds"

        @Suppress("unused")
        private fun JsonObject.int(name: String) = this[name]?.jsonPrimitive?.intOrNull
    }
}
