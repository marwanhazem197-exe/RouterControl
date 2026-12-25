package com.routercontrol

import org.jsoup.Jsoup
import java.io.IOException
import java.util.Locale

data class WifiMacRule(val id: String, val ssid: String, val deviceName: String, val mac: String)

data class WifiMacFilter(
    val enabled: Boolean,
    val blacklist: Boolean,
    val networks: List<String>,
    val rules: List<WifiMacRule>
)

internal data class WifiMacFilterPage(val filter: WifiMacFilter, val token: String) {
    companion object {
        const val PATH = "/html/bbsp/wlanmacfilter/wlanmacfilter.asp"
        const val DOMAIN = "InternetGatewayDevice.X_HW_Security.WLANMacFilter"

        private val macPattern = Regex("(?:[0-9A-F]{2}:){5}[0-9A-F]{2}")
        private val ssidPattern = Regex("SSID-[1-9][0-9]*")
        private val ruleIdPattern = Regex("${Regex.escape(DOMAIN)}\\.[1-9][0-9]*")
        private val array = Regex("""\bvar\s+MacFilterSrc\s*=\s*new\s+Array\s*\((.*?)\)\s*;""", RegexOption.DOT_MATCHES_ALL)
        internal const val JS_STRING = """"((?:\\.|[^"\\])*)""""
        private val rule = Regex("""new\s+stMacFilter\s*\(\s*$JS_STRING\s*,\s*$JS_STRING\s*,\s*$JS_STRING\s*,\s*$JS_STRING\s*\)""")
        private val ssidInfo = Regex("""new\s+stSsidBandInfo\s*\(\s*$JS_STRING\s*,""")
        private val wlanDomain = Regex("""InternetGatewayDevice\.LANDevice\.1\.WLANConfiguration\.([1-9][0-9]*)""")
        private val jsEscape = Regex("""\\(?:x([0-9a-fA-F]{2})|u([0-9a-fA-F]{4})|(["'\\/nrt]))""")

        fun normalizeMac(value: String): String? {
            val normalized = value.trim().uppercase(Locale.ROOT)
            if (!macPattern.matches(normalized) || normalized.all { it == '0' || it == ':' }) return null
            return normalized.takeIf { (it.substring(0, 2).toInt(16) and 1) == 0 }
        }

        fun parse(html: String): WifiMacFilterPage {
            val document = Jsoup.parse(html)
            val script = document.select("script").joinToString("\n") { it.data() }
            val token = document.selectFirst("input#onttoken, input[name=onttoken]")?.attr("value")
                ?.takeIf { it.isNotBlank() && it.length <= 512 }
                ?: invalidPage()
            val enabled = readFlag(script, "enableFilter")
            val blacklist = !readFlag(script, "Mode")
            val networks = document.select("select#ssidindex option").map { it.attr("value") }
                .filter(ssidPattern::matches).ifEmpty {
                    ssidInfo.findAll(script).mapNotNull { entry ->
                        wlanDomain.matchEntire(decodeJs(entry.groupValues[1]))
                            ?.groupValues?.get(1)?.let { "SSID-$it" }
                    }.toList()
                }.distinct()
            if (networks.isEmpty()) invalidPage()
            val rawRules = array.find(script)?.groupValues?.get(1) ?: invalidPage()
            val rules = rule.findAll(rawRules).map { match ->
                val (id, ssid, name, rawMac) = match.destructured.toList().map(::decodeJs)
                val mac = normalizeMac(rawMac) ?: invalidPage()
                if (!ruleIdPattern.matches(id) || !ssidPattern.matches(ssid)) invalidPage()
                WifiMacRule(id, ssid, name, mac)
            }.toList()
            if (rule.replace(rawRules, "").replace(Regex("""\bnull\b|[\s,]"""), "").isNotEmpty()) invalidPage()
            if (rules.map { it.id }.toSet().size != rules.size) invalidPage()
            return WifiMacFilterPage(WifiMacFilter(enabled, blacklist, networks, rules), token)
        }

        internal fun readFlag(script: String, name: String): Boolean =
            Regex("""\bvar\s+$name\s*=\s*['"]([01])['"]\s*;""").find(script)
                ?.groupValues?.get(1)?.let { it == "1" } ?: invalidPage()

        internal fun decodeJs(value: String): String = jsEscape.replace(value) {
            val hex = it.groupValues[1].ifEmpty { it.groupValues[2] }
            if (hex.isNotEmpty()) hex.toInt(16).toChar().toString() else when (it.groupValues[3]) {
                "n" -> "\n"
                "r" -> "\r"
                "t" -> "\t"
                else -> it.groupValues[3]
            }
        }

        private fun invalidPage(): Nothing =
            throw IOException("تعذر قراءة إعدادات فلترة Wi-Fi من الراوتر. تأكد من الجلسة وإصدار الراوتر.")
    }
}
