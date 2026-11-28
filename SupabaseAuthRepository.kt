package com.gtdayn.app.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * ============ الإعدادات: غيّر هذين السطرين ============
 * انسخهم من Supabase: Project Settings > API
 */
const val SUPABASE_URL = "https://skkvhplchwxjdaoxoacw.supabase.co"
const val SUPABASE_ANON_KEY = "sb_publishable_M94vRMvLxnbjVbSJ5E1Fqw_gvugmIYO"

/**
 * تسجيل الدخول بالبريد عبر Supabase:
 * - requestOtp: يرسل رمز من 6 أرقام للبريد.
 * - verifyOtp: يتحقق من الرمز. إذا الحساب جديد (ما له اسم مستخدم) يرجع pendingToken.
 * - createAccount: يحفظ اسم المستخدم وكلمة السر.
 * - login: دخول بالبريد وكلمة السر للحسابات الموجودة.
 */
class SupabaseAuthRepository : AuthRepository {

    override suspend fun requestOtp(email: String) {
        request(
            "POST", "/auth/v1/otp",
            JSONObject().put("email", email).put("create_user", true),
            bearer = null
        )
    }

    override suspend fun verifyOtp(email: String, code: String): OtpCheck {
        val r = try {
            request(
                "POST", "/auth/v1/verify",
                JSONObject().put("type", "email").put("email", email).put("token", code),
                bearer = null
            )
        } catch (e: AuthException) {
            throw passThroughOr(e, "invalid_code")
        }
        val accessToken = r.getString("access_token")
        val user = r.getJSONObject("user")
        val username = user.optJSONObject("user_metadata")?.optString("username").orEmpty()
        return if (username.isEmpty()) {
            OtpCheck(isNewUser = true, pendingToken = accessToken)
        } else {
            OtpCheck(isNewUser = false, pendingToken = null)
        }
    }

    override suspend fun createAccount(pendingToken: String, username: String, password: String): Session {
        val body = JSONObject()
            .put("password", password)
            .put("data", JSONObject().put("username", username))
        val r = request("PUT", "/auth/v1/user", body, bearer = pendingToken)
        return Session(
            token = pendingToken,
            email = r.getString("email"),
            username = username
        )
    }

    override suspend fun login(email: String, password: String): Session {
        val r = try {
            request(
                "POST", "/auth/v1/token?grant_type=password",
                JSONObject().put("email", email).put("password", password),
                bearer = null
            )
        } catch (e: AuthException) {
            throw passThroughOr(e, "invalid_credentials")
        }
        val username = r.getJSONObject("user")
            .optJSONObject("user_metadata")?.optString("username").orEmpty()
        return Session(
            token = r.getString("access_token"),
            email = email,
            username = username
        )
    }

    /** أخطاء الشبكة والحد المسموح تمرّ كما هي، والباقي يُترجم لخطأ مناسب للشاشة. */
    private fun passThroughOr(e: AuthException, fallback: String): AuthException =
        if (e.message == "network" || e.message == "rate_limited") e else AuthException(fallback)

    private suspend fun request(
        method: String,
        path: String,
        body: JSONObject?,
        bearer: String?
    ): JSONObject = withContext(Dispatchers.IO) {
        val conn = (URL(SUPABASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 15_000
            doOutput = body != null
            setRequestProperty("apikey", SUPABASE_ANON_KEY)
            setRequestProperty("Authorization", "Bearer ${bearer ?: SUPABASE_ANON_KEY}")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val errCode = runCatching { JSONObject(text).optString("error_code") }
                    .getOrDefault("")
                throw AuthException(
                    when {
                        code == 429 || errCode.contains("rate") -> "rate_limited"
                        errCode.isNotEmpty() -> errCode
                        else -> "http_$code"
                    }
                )
            }
            JSONObject(text.ifBlank { "{}" })
        } catch (e: AuthException) {
            throw e
        } catch (e: Exception) {
            throw AuthException("network")
        } finally {
            conn.disconnect()
        }
    }
}
