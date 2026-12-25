package com.routercontrol

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

internal data class TimedWifiBlock(val rule: WifiMacRule, val expiresAt: Long)

internal class DevicePreferences(private val preferences: SharedPreferences, private val routerIp: String) {
    private val knownKey = "known:$routerIp"
    private val timerKey = "timed-wifi:$routerIp"

    fun recordDevices(devices: List<RouterDevice>): List<RouterDevice> {
        val observed = devices.mapNotNull { device ->
            WifiMacFilterPage.normalizeMac(device.mac)?.let { it to device }
        }.distinctBy { it.first }
        val previous = preferences.getStringSet(knownKey, null)?.toSet()
        val latest = previous.orEmpty() + observed.map { it.first }
        if (previous == null || latest != previous) preferences.edit().putStringSet(knownKey, latest).apply()
        return if (previous == null) emptyList() else observed.filter { it.first !in previous }.map { it.second }
    }

    @Synchronized
    fun timers(): List<TimedWifiBlock> {
        val rows = JSONArray(preferences.getString(timerKey, "[]") ?: "[]")
        return (0 until rows.length()).mapNotNull { index ->
            val value = rows.optJSONObject(index) ?: return@mapNotNull null
            val mac = WifiMacFilterPage.normalizeMac(value.optString("mac")) ?: return@mapNotNull null
            val id = value.optString("id")
            val ssid = value.optString("ssid")
            val expiry = value.optLong("until")
            if (id.isBlank() || ssid.isBlank() || expiry <= 0) return@mapNotNull null
            TimedWifiBlock(WifiMacRule(id, ssid, value.optString("name"), mac), expiry)
        }
    }

    @Synchronized
    fun schedule(block: TimedWifiBlock) {
        save(timers().filterNot { it.rule.id == block.rule.id } + block)
    }

    @Synchronized
    fun clear(rule: WifiMacRule) {
        val current = timers()
        val remaining = current.filterNot { it.rule.id == rule.id && it.rule.mac == rule.mac && it.rule.ssid == rule.ssid }
        if (remaining.size != current.size) save(remaining)
    }

    private fun save(blocks: List<TimedWifiBlock>) {
        val rows = JSONArray()
        for (block in blocks) {
            rows.put(JSONObject()
                .put("id", block.rule.id)
                .put("ssid", block.rule.ssid)
                .put("name", block.rule.deviceName)
                .put("mac", block.rule.mac)
                .put("until", block.expiresAt))
        }
        if (!preferences.edit().putString(timerKey, rows.toString()).commit()) {
            throw IOException("تعذر حفظ موعد فك الحظر.")
        }
    }
}
