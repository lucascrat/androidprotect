package com.androidprotect.gravador.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class LoginResult(
    val token: String,
    val linkToken: String,
    val email: String,
    val name: String
)

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(val message: String) : ApiResult<Nothing>()
}

object ApiService {

    private const val BASE_URL = "https://androidprotect.appbr.pro"
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun login(email: String, password: String): ApiResult<LoginResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject().apply {
                    put("email", email.trim().lowercase())
                    put("password", password)
                }.toString().toRequestBody(JSON)
                val req = Request.Builder()
                    .url("$BASE_URL/api/auth/login")
                    .post(body)
                    .build()
                val resp = client.newCall(req).execute()
                val json = JSONObject(resp.body?.string() ?: "{}")
                if (!resp.isSuccessful) {
                    return@runCatching ApiResult.Error(json.optString("error", "Erro ao entrar"))
                }
                val user = json.getJSONObject("user")
                ApiResult.Success(LoginResult(
                    token     = json.getString("token"),
                    linkToken = user.getString("linkToken"),
                    email     = user.getString("email"),
                    name      = user.getString("username")
                ))
            }.getOrElse { ApiResult.Error(it.message ?: "Erro de conexão") }
        }

    suspend fun register(name: String, email: String, password: String): ApiResult<LoginResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = JSONObject().apply {
                    put("username", name.trim())
                    put("email", email.trim().lowercase())
                    put("password", password)
                }.toString().toRequestBody(JSON)
                val req = Request.Builder()
                    .url("$BASE_URL/api/auth/register")
                    .post(body)
                    .build()
                val resp = client.newCall(req).execute()
                val json = JSONObject(resp.body?.string() ?: "{}")
                if (!resp.isSuccessful) {
                    return@runCatching ApiResult.Error(json.optString("error", "Erro ao cadastrar"))
                }
                val user = json.getJSONObject("user")
                ApiResult.Success(LoginResult(
                    token     = json.getString("token"),
                    linkToken = user.getString("linkToken"),
                    email     = user.getString("email"),
                    name      = user.getString("username")
                ))
            }.getOrElse { ApiResult.Error(it.message ?: "Erro de conexão") }
        }

    suspend fun registerDevice(sessionToken: String, nickname: String, existingDeviceToken: String? = null): ApiResult<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bodyJson = JSONObject().apply {
                    put("nickname", nickname)
                    if (!existingDeviceToken.isNullOrBlank()) put("deviceToken", existingDeviceToken)
                }.toString().toRequestBody(JSON)
                val req = Request.Builder()
                    .url("$BASE_URL/api/gravador/register-device")
                    .addHeader("Authorization", "Bearer $sessionToken")
                    .post(bodyJson)
                    .build()
                val resp = client.newCall(req).execute()
                val raw = resp.body?.string() ?: ""
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (!resp.isSuccessful) {
                    return@runCatching ApiResult.Error(json?.optString("error", "") ?.takeIf { it.isNotBlank() } ?: "Erro ao registrar aparelho (${resp.code})")
                }
                if (json == null) return@runCatching ApiResult.Error("Resposta inválida do servidor")
                ApiResult.Success(Pair(json.getString("deviceToken"), json.getString("nickname")))
            }.getOrElse { ApiResult.Error(it.message ?: "Erro de conexão") }
        }

    suspend fun verifyDevice(sessionToken: String, deviceToken: String): ApiResult<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$BASE_URL/api/gravador/verify-device?deviceToken=${deviceToken}")
                    .addHeader("Authorization", "Bearer $sessionToken")
                    .get()
                    .build()
                val resp = client.newCall(req).execute()
                val body = resp.body?.string() ?: ""
                when {
                    resp.isSuccessful -> ApiResult.Success(true)
                    // Only treat as "not found" when server explicitly confirms the token is unknown
                    resp.code == 404 && body.contains("Aparelho não encontrado") -> ApiResult.Error("not_found")
                    // Any other error (network, 500, old-server 404, etc.) → assume valid, keep user on MAIN
                    else -> ApiResult.Success(false)
                }
            }.getOrElse { ApiResult.Success(false) } // network error → don't redirect
        }

    suspend fun checkLiveCommand(deviceToken: String, linkToken: String): String =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$BASE_URL/api/gravador/live/command/$deviceToken?linkToken=$linkToken")
                    .get()
                    .build()
                val resp = client.newCall(req).execute()
                val json = org.json.JSONObject(resp.body?.string() ?: "{}")
                if (json.optBoolean("stream")) "stream" else "idle"
            }.getOrElse { "idle" }
        }

    suspend fun sendLiveChunk(deviceToken: String, linkToken: String, pcmBytes: ByteArray, sampleRate: Int = 16000): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = pcmBytes.toRequestBody("application/octet-stream".toMediaType())
                val req = Request.Builder()
                    .url("$BASE_URL/api/gravador/live/chunk/$deviceToken?linkToken=$linkToken")
                    .addHeader("X-SR", sampleRate.toString())
                    .post(body)
                    .build()
                val resp = client.newCall(req).execute()
                resp.isSuccessful
            }.getOrElse { false }
        }

    suspend fun uploadAudio(deviceId: String, linkToken: String, file: File): ApiResult<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val multipart = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart(
                        "file", file.name,
                        file.asRequestBody("audio/aac".toMediaType())
                    )
                    .build()
                val req = Request.Builder()
                    .url("$BASE_URL/upload/audio/$deviceId?linkToken=$linkToken")
                    .post(multipart)
                    .build()
                val resp = client.newCall(req).execute()
                val json = JSONObject(resp.body?.string() ?: "{}")
                if (!resp.isSuccessful || json.optBoolean("success") == false) {
                    return@runCatching ApiResult.Error(json.optString("error", "Falha no envio"))
                }
                ApiResult.Success(json.optString("fileName", file.name))
            }.getOrElse { ApiResult.Error(it.message ?: "Erro de conexão") }
        }
}
