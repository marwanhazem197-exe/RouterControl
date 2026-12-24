package com.routercontrol

import android.util.Base64
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSession
import javax.net.ssl.X509TrustManager
import java.util.concurrent.TimeUnit

data class RouterDevice(
    val domain: String,
    val name: String,
    val ip: String,
    val mac: String,
    val remainingTime: String,
    val deviceType: String,
    val interfaceType: String,
    val addressSource: String,
    val connectedTime: String
) {
    val displayName: String
        get() = name.ifBlank { deviceType.ifBlank { "جهاز غير معروف" } }
}

class RouterApi(hostInput: String) {
    private val host = hostInput.trim()
        .removePrefix("https://")
        .removePrefix("http://")
        .trimEnd('/')
        .substringBefore('/')

    private val baseUrl = "https://$host"

    private val cookieJar = RouterCookieJar()
    private val responseDiagnostics = mutableListOf<String>()

    @Synchronized
    private fun recordResponse(step: String, response: okhttp3.Response) {
        val rawCookieNames = response.headers.values("Set-Cookie").mapNotNull { header ->
            header.substringBefore(';').substringBefore('=').trim().takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
        }.distinct().sorted()
        val parsedCookieNames = response.headers.values("Set-Cookie").mapNotNull { header ->
            Cookie.parse(response.request.url, header)?.name
        }.distinct().sorted()
        responseDiagnostics.removeAll { it.startsWith("$step:") }
        responseDiagnostics.add("$step: HTTP ${response.code}; Set-Cookie headers=${if (rawCookieNames.isEmpty()) "لا يوجد" else rawCookieNames.joinToString(",")}; parsed=${if (parsedCookieNames.isEmpty()) "لا يوجد" else parsedCookieNames.joinToString(",")}")
    }

    @Synchronized
    private fun responseTrace(): String = responseDiagnostics.joinToString(" | ").ifBlank { "لا توجد تفاصيل" }
    private val pinnedTrustManager = RouterCertificateTrustManager()
    private val sslContext = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(pinnedTrustManager), java.security.SecureRandom())
    }
    private val pinnedHostnameVerifier = HostnameVerifier { requestedHost, session ->
        requestedHost == RouterCertificateTrustManager.PINNED_HOST &&
            RouterCertificateTrustManager.sessionMatchesPinnedCertificate(session)
    }
    private val client = OkHttpClient.Builder()
        .sslSocketFactory(sslContext.socketFactory, pinnedTrustManager)
        .hostnameVerifier(pinnedHostnameVerifier)
        .cookieJar(cookieJar)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun login(username: String, password: String): String {
        require(host.isNotBlank()) { "اكتب عنوان الراوتر بشكل صحيح." }
        require(username.isNotBlank() && password.isNotEmpty()) { "اكتب اسم المستخدم وكلمة المرور." }

        val root = request("$baseUrl/", "GET").newBuilder()
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        client.newCall(root).execute().use { response ->
            recordResponse("ROOT", response)
            if (!response.isSuccessful) {
                throw IOException("تعذر فتح صفحة الراوتر. HTTP ${response.code}")
            }
        }

        val tokenRequest = Request.Builder()
            .url("$baseUrl/html/ssmp/common/GetRandToken.asp")
            .post(FormBody.Builder().build())
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$baseUrl/")
            .build()

        val token = client.newCall(tokenRequest).execute().use { response ->
            recordResponse("TOKEN", response)
            if (!response.isSuccessful) throw IOException("فشل طلب رمز الحماية. HTTP ${response.code}")
            response.body?.string()?.trim()?.trim('"', '\'')?.trim()
                ?: throw IOException("الراوتر لم يُرجع رمز الحماية.")
        }
        if (token.isBlank() || token.length > 512 || token.contains('<')) {
            throw IOException("صيغة رمز الحماية غير متوقعة؛ لم يتم إرسال بيانات الدخول.")
        }

        val loginBody = FormBody.Builder()
            .add("UserName", username)
            // Match the router web form: Base64 first, then form encoding in OkHttp.
            .add("PassWord", Base64.encodeToString(password.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
            .add("Language", "english")
            .add("x.X_HW_Token", token)
            .build()

        val loginRequest = Request.Builder()
            .url("$baseUrl/login.cgi")
            .post(loginBody)
            .header("Referer", "$baseUrl/")
            .header("X-Requested-With", "XMLHttpRequest")
            .build()

        val loginResponse = client.newCall(loginRequest).execute().use { response ->
            recordResponse("LOGIN", response)
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("فشل تسجيل الدخول. HTTP ${response.code}")
            }
            body
        }

        val rejected = loginResponse.contains("login failed", ignoreCase = true) ||
            loginResponse.contains("invalid password", ignoreCase = true) ||
            loginResponse.contains("用户名或密码错误")
        if (rejected) {
            throw IOException("الراوتر رفض تسجيل الدخول. راجع اسم المستخدم وكلمة المرور.")
        }

        // Some Huawei firmware versions do not expose the session cookie in a
        // predictable way. Verify the session by requesting a page that requires
        // authentication instead of treating one cookie name as the only proof.
        verifyAuthenticatedSession()

        return "تم تسجيل الدخول بنجاح."
    }

    private fun verifyAuthenticatedSession() {
        val protectedRequest = Request.Builder()
            .url("$baseUrl/html/bbsp/common/GetLanUserDhcpInfo.asp")
            .post(FormBody.Builder().build())
            .header("Accept", "*/*")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", baseUrl)
            .header("Referer", "$baseUrl/CustomApp/mainpage.asp")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .build()

        try {
            client.newCall(protectedRequest).execute().use { response ->
                recordResponse("PROTECTED", response)
                val contentType = response.header("Content-Type").orEmpty()
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val cookieInfo = cookieJar.diagnosticFor(protectedRequest.url)
                    throw IOException("فشل اختبار جلسة الراوتر (HTTP ${response.code}). المرسلة: ${cookieInfo.sent}. المحفوظة: ${cookieJar.storedNames()}. المستلمة: ${cookieJar.receivedNames()}. تفاصيل المراحل: ${responseTrace()}.")
                }
                val hasDeviceData =
                    Regex("new\\s+DHCPInfo\\s*\\(", RegexOption.IGNORE_CASE).containsMatchIn(body) ||
                    Regex("UserDhcpinfo", RegexOption.IGNORE_CASE).containsMatchIn(body)
                if (hasDeviceData) return

                val reason = when {
                    body.isBlank() -> "الراوتر أرجع استجابة فارغة"
                    body.contains("login", ignoreCase = true) ||
                        body.contains("password", ignoreCase = true) -> "الراوتر أعاد صفحة تسجيل الدخول"
                    body.contains("<html", ignoreCase = true) -> "الراوتر أعاد صفحة HTML بدل بيانات الأجهزة"
                    else -> "الراوتر أرجع صيغة بيانات غير متوقعة"
                }
                throw IOException("تعذر تأكيد جلسة الدخول: $reason. نوع الاستجابة: ${contentType.ifBlank { "غير محدد" }}.")
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("تعذر اختبار جلسة الراوتر: ${e.javaClass.simpleName}.")
        }
    }

    suspend fun fetchDevices(): List<RouterDevice> {
        val request = Request.Builder()
            .url("$baseUrl/html/bbsp/common/GetLanUserDhcpInfo.asp")
            .post(FormBody.Builder().build())
            .header("Accept", "*/*")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", baseUrl)
            .header("Referer", "$baseUrl/CustomApp/mainpage.asp")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .build()

        val responseText = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val cookieInfo = cookieJar.diagnosticFor(request.url)
                throw IOException("تعذر قراءة الأجهزة. HTTP ${response.code}. المرسلة: ${cookieInfo.sent}. المحفوظة: ${cookieJar.storedNames()}. المستلمة: ${cookieJar.receivedNames()}. تفاصيل المراحل: ${responseTrace()}.")
            }
            response.body?.string().orEmpty()
        }
        val devices = RouterDeviceParser.parse(responseText)
        if (devices.isEmpty()) {
            throw IOException("وصل رد من الراوتر لكن لم نتمكن من استخراج الأجهزة. نحتاج عينة Response منقحة.")
        }
        return devices
    }

    private fun request(url: String, method: String): Request {
        val builder = Request.Builder().url(url)
        if (method == "GET") builder.get()
        return builder.build()
    }
}

/**
 * Trust only the exact Huawei ONT certificate exported from this router.
 * This is intentionally restricted to 192.168.100.1; it is not a global
 * "trust all certificates" bypass.
 */
private class RouterCertificateTrustManager : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Client certificates are not accepted")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull()
            ?: throw CertificateException("Router certificate is missing")
        try {
            leaf.checkValidity()
        } catch (e: Exception) {
            throw CertificateException("Router certificate is expired or not yet valid", e)
        }
        if (!matchesPinnedCertificate(leaf)) {
            throw CertificateException("Router certificate does not match the pinned Huawei certificate")
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        const val PINNED_HOST = "192.168.100.1"
        private const val PINNED_SHA256 = "c0cfc699c7742849483cd430f7480d7b46c3cb2ec75b83d091b3c120d3852db9"

        private fun matchesPinnedCertificate(certificate: X509Certificate): Boolean {
            val digest = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            val actual = digest.joinToString("") { "%02x".format(it) }
            return actual.equals(PINNED_SHA256, ignoreCase = true)
        }

        fun sessionMatchesPinnedCertificate(session: SSLSession): Boolean {
            return try {
                val certificate = session.peerCertificates.firstOrNull() as? X509Certificate
                    ?: return false
                matchesPinnedCertificate(certificate)
            } catch (_: Exception) {
                false
            }
        }
    }
}

private class RouterCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()
    private var lastSentUrl: String? = null
    private var lastSentNames: List<String> = emptyList()
    private val receivedNames = linkedSetOf<String>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, newCookies: List<Cookie>) {
        receivedNames.addAll(newCookies.map { it.name })
        cookies.removeAll { old -> newCookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path } }
        cookies.addAll(newCookies)
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        cookies.removeAll { it.expiresAt < System.currentTimeMillis() }
        val matching = cookies.filter { it.matches(url) }
        lastSentUrl = url.encodedPath
        lastSentNames = matching.map { it.name }.distinct().sorted()
        return matching
    }

    @Synchronized
    fun diagnosticFor(url: HttpUrl): CookieDiagnostics {
        val names = if (lastSentUrl == url.encodedPath) lastSentNames else emptyList()
        return CookieDiagnostics(
            sent = if (names.isEmpty()) "لا يوجد" else names.joinToString(", "),
        )
    }

    @Synchronized
    fun receivedNames(): String =
        if (receivedNames.isEmpty()) "لا يوجد" else receivedNames.sorted().joinToString(", ")

    @Synchronized
    fun storedNames(): String {
        cookies.removeAll { it.expiresAt < System.currentTimeMillis() }
        val names = cookies.map { it.name }.distinct().sorted()
        return if (names.isEmpty()) "لا يوجد" else names.joinToString(", ")
    }

    @Synchronized
    fun hasCookie(name: String): Boolean =
        cookies.any { it.name == name && it.expiresAt >= System.currentTimeMillis() }
}

private data class CookieDiagnostics(val sent: String)

private object RouterDeviceParser {
    fun parse(source: String): List<RouterDevice> {
        val result = mutableListOf<RouterDevice>()
        val marker = Regex("new\\s+DHCPInfo\\s*\\(")
        var searchFrom = 0

        while (true) {
            val match = marker.find(source, searchFrom) ?: break
            val parsed = readArguments(source, match.range.last + 1)
            if (parsed != null && parsed.first.size >= 9) {
                val fields = parsed.first.take(9)
                val sourceType = fields[7]
                val bridge = sourceType != "Static" && sourceType != "DHCP"
                result += RouterDevice(
                    domain = fields[0],
                    name = fields[1],
                    ip = if (bridge) "--" else fields[2],
                    mac = fields[3],
                    remainingTime = fields[4],
                    deviceType = if (bridge) "--" else fields[5],
                    interfaceType = fields[6],
                    addressSource = sourceType,
                    connectedTime = fields[8]
                )
            }
            searchFrom = (parsed?.second ?: match.range.last + 1).coerceAtLeast(match.range.last + 1)
        }
        return result
    }

    private fun readArguments(source: String, start: Int): Pair<List<String>, Int>? {
        val values = mutableListOf<String>()
        var i = start
        while (i < source.length) {
            while (i < source.length && (source[i].isWhitespace() || source[i] == ',')) i++
            if (i >= source.length) return null
            if (source[i] == ')') return values to (i + 1)
            if (source[i] == '\'' || source[i] == '"') {
                val parsed = readJsString(source, i) ?: return null
                values += parsed.first
                i = parsed.second
            } else {
                val begin = i
                while (i < source.length && source[i] != ',' && source[i] != ')') i++
                values += source.substring(begin, i).trim().let { if (it == "null" || it == "undefined") "" else it }
            }
        }
        return null
    }

    private fun readJsString(source: String, start: Int): Pair<String, Int>? {
        val quote = source[start]
        val out = StringBuilder()
        var i = start + 1
        while (i < source.length) {
            val ch = source[i++]
            if (ch == quote) return out.toString() to i
            if (ch != '\\') {
                out.append(ch)
                continue
            }
            if (i >= source.length) return null
            when (val escaped = source[i++]) {
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                '\\' -> out.append('\\')
                '\'' -> out.append('\'')
                '"' -> out.append('"')
                'x' -> {
                    if (i + 2 > source.length) return null
                    out.append(source.substring(i, i + 2).toIntOrNull(16)?.toChar() ?: return null)
                    i += 2
                }
                'u' -> {
                    if (i + 4 > source.length) return null
                    out.append(source.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: return null)
                    i += 4
                }
                '\n' -> Unit
                else -> out.append(escaped)
            }
        }
        return null
    }
}
