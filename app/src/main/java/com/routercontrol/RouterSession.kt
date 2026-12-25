package com.routercontrol

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException

internal class RouterSession {
    var api by mutableStateOf<RouterApi?>(null)
    var devices by mutableStateOf<List<RouterDevice>>(emptyList())
    var wifiFilter by mutableStateOf<WifiMacFilter?>(null)
    var internetFilter by mutableStateOf<InternetMacFilter?>(null)
    val busy = mutableStateOf(false)
    var probing by mutableStateOf(false)
    var fault by mutableStateOf("")
        private set
    var notice by mutableStateOf("")
        private set

    fun reset() {
        api = null
        devices = emptyList()
        wifiFilter = null
        internetFilter = null
        fault = ""
        notice = ""
    }

    fun confirmRead() {
        notice = "جلسة الراوتر متصلة. فحص القراءة الدوري شغّال."
    }

    fun failRead(error: IOException) {
        if (error is RouterReadException && error.accessDenied) {
            fault = "الراوتر رفض قراءة الأجهزة من الجلسة الحالية (HTTP ${error.status}). سجّل الدخول من جديد."
            wifiFilter = null
            internetFilter = null
        } else {
            notice = "تعذر فحص اتصال الجلسة. التطبيق هيعيد فحص القراءة."
        }
    }
}
