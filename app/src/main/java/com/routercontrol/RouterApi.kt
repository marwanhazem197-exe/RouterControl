package com.routercontrol

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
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
    private val host = hostInput.trim().removePrefix("https://")
        .removePrefix("http://").trimEnd('/').substringBefore('/')
    private val baseUrl = "https://$host"
    private val cookieJar = RouterCookieJar()
    private val client = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun login(username: String, password: String): String =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            require(host.isNotBlank()) { "اكتب عنوان الراوتر بشكل صحيح." }
            require(username.isNotBlank() && password.isNotEmpty()) { "اكتب اسم المستخدم وكلمة المرور." }

            val root = Request.Builder().url("$baseUrl/")
                .header("Accept", "text/html,application/xhtml+xml").get().build()
            client.newCall(root).execute().use { response ->
                if (!response.isSuccessful) throw IOException("تعذر فتح صفحة الراوتر. HTTP ${response.code}")
            }

            val tokenRequest = Request.Builder()
                .url("$baseUrl/html/ssmp/common/GetRandToken.asp")
                .post(FormBody.Builder().build())
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", "$baseUrl/")
                .build()
            val token = client.newCall(tokenRequest).execute().use { response ->
                if (!response.isSuccessful) throw IOException("فشل طلب رمز الحماية. HTTP ${response.code}")
                response.body?.string()?.trim()?.trim('"', '\'')?.trim()
                    ?: throw IOException("الراوتر لم يُرجع رمز الحماية.")
            }
            if (token.isBlank() || token.length > 512 || token.contains('<')) {
                throw IOException("صيغة رمز الحماية غير متوقعة؛ لم يتم إرسال بيانات الدخول.")
            }

            val form = FormBody.Builder()
                .add("UserName", username)
                .add("PassWord", password)
                .add("Language", "english")
                .add("x.X_HW_Token", token)
                .build()
            val loginRequest = Request.Builder().url("$baseUrl/login.cgi").post(form)
                .header("Referer", "$baseUrl/")
                .header("X-Requested-With", "XMLHttpRequest").build()
            client.newCall(loginRequest).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw IOException("فشل تسجيل الدخول. HTTP ${response.code}")
                val rejected = body.contains("login failed", true) ||
                    body.contains("invalid password", true) ||
                    body.contains("用户名或密码错误")
                if (rejected || !cookieJar.hasCookie("CookieHttps")) {
                    throw IOException("لم يتم تأكيد تسجيل الدخول. راجع بيانات الدخول أو استجابة الراوتر.")
                }
            }
            "تم تسجيل الدخول، وجاري قراءة الأجهزة."
        }

    suspend fun fetchDevices(): List<RouterDevice> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val request = Request.Builder()
                .url("$baseUrl/html/bbsp/common/GetLanUserDhcpInfo.asp")
                .post(FormBody.Builder().build())
                .header("Accept", "*/*")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", "$baseUrl/")
                .build()
            val body = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("تعذر قراءة الأجهزة. HTTP ${response.code}")
                response.body?.string().orEmpty()
            }
            RouterDeviceParser.parse(body).also {
                if (it.isEmpty()) throw IOException("وصل رد من الراوتر لكن صيغة قائمة الأجهزة غير متوقعة.")
            }
        }
}

private class RouterCookieJar : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, newCookies: List<Cookie>) {
        cookies.removeAll { old ->
            newCookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path }
        }
        cookies.addAll(newCookies)
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        cookies.removeAll { it.expiresAt < System.currentTimeMillis() }
        return cookies.filter { it.matches(url) }
    }

    @Synchronized
    fun hasCookie(name: String): Boolean =
        cookies.any { it.name == name && it.expiresAt >= System.currentTimeMillis() }
}

private object RouterDeviceParser {
    fun parse(source: String): List<RouterDevice> {
        val result = mutableListOf<RouterDevice>()
        val marker = Regex("new\\s+DHCPInfo\\s*\\(")
        var cursor = 0
        while (true) {
            val match = marker.find(source, cursor) ?: break
            val parsed = readArguments(source, match.range.last + 1)
            val args = parsed?.first
            if (args != null && args.size >= 9) {
                val sourceType = args[7]
                val bridge = sourceType != "Static" && sourceType != "DHCP"
                result += RouterDevice(
                    domain = args[0], name = args[1],
                    ip = if (bridge) "--" else args[2], mac = args[3],
                    remainingTime = args[4],
                    deviceType = if (bridge) "--" else args[5],
                    interfaceType = args[6], addressSource = sourceType,
                    connectedTime = args[8]
                )
            }
            cursor = (parsed?.second ?: match.range.last + 1).coerceAtLeast(match.range.last + 1)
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
                val value = readJsString(source, i) ?: return null
                values += value.first
                i = value.second
            } else {
                val begin = i
                while (i < source.length && source[i] != ',' && source[i] != ')') i++
                values += source.substring(begin, i).trim()
                    .let { if (it == "null" || it == "undefined") "" else it }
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
            if (ch != '\\') { out.append(ch); continue }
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
