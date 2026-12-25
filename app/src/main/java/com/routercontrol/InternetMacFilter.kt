package com.routercontrol

import org.jsoup.Jsoup
import java.io.IOException

data class InternetMacRule(val id: String, val deviceName: String, val mac: String)

data class InternetMacFilter(
    val enabled: Boolean,
    val blacklist: Boolean,
    val rules: List<InternetMacRule>
)

internal data class InternetMacFilterPage(val filter: InternetMacFilter, val token: String) {
    companion object {
        const val PATH = "/html/bbsp/macfilter/macfilter.asp"
        const val DOMAIN = "InternetGatewayDevice.X_HW_Security.MacFilter"
        private const val JS_STRING = WifiMacFilterPage.JS_STRING
        private val ruleId = Regex("${Regex.escape(DOMAIN)}\\.[1-9][0-9]*")
        private val rulesArray = Regex("""\bvar\s+MacFilter\s*=\s*new\s+Array\s*\((.*?)\)\s*;""", RegexOption.DOT_MATCHES_ALL)
        private val rule = Regex("""new\s+stMacFilter\s*\(\s*$JS_STRING\s*,\s*$JS_STRING\s*,\s*$JS_STRING\s*\)""")

        fun parse(html: String): InternetMacFilterPage {
            val doc = Jsoup.parse(html)
            val script = doc.select("script").joinToString("\n") { it.data() }
            val token = doc.selectFirst("input#hwonttoken, input#onttoken, input[name=onttoken]")
                ?.attr("value")?.takeIf { it.isNotBlank() && it.length <= 512 } ?: invalidPage()
            val enabled = WifiMacFilterPage.readFlag(script, "enableFilter")
            val blacklist = !WifiMacFilterPage.readFlag(script, "Mode")
            val raw = rulesArray.find(script)?.groupValues?.get(1) ?: invalidPage()
            if (rule.replace(raw, "").replace(Regex("""\bnull\b|[\s,]"""), "").isNotEmpty()) invalidPage()
            val rules = rule.findAll(raw).map { match ->
                val (id, rawMac, name) = match.destructured.toList().map { WifiMacFilterPage.decodeJs(it) }
                if (!ruleId.matches(id)) invalidPage()
                val mac = WifiMacFilterPage.normalizeMac(rawMac) ?: invalidPage()
                InternetMacRule(id, name.trim(), mac)
            }.toList()
            if (rules.map { it.id }.toSet().size != rules.size) invalidPage()
            return InternetMacFilterPage(InternetMacFilter(enabled, blacklist, rules), token)
        }

        private fun invalidPage(): Nothing =
            throw IOException("تعذر قراءة إعدادات إيقاف الإنترنت من الراوتر.")
    }
}
