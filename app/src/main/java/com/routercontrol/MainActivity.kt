package com.routercontrol
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private val Bg = Color(0xFF0A0D12)
private val Panel = Color(0xFF151B24)
private val Accent = Color(0xFF00E5A0)
private val Muted = Color(0xFF9AA7B5)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RouterControlApp(lifecycle) }
    }
}

@Composable
fun RouterControlApp(lifecycle: Lifecycle) {
    var routerIp by remember { mutableStateOf("192.168.100.1") }
    var connection by remember { mutableStateOf("غير متصل") }
    var details by remember { mutableStateOf("اتصل بشبكة الراوتر ثم اختبر الاتصال.") }
    var selected by remember { mutableIntStateOf(0) }
    val session = remember(routerIp) { RouterSession() }
    val sessionClient = session.api
    val scope = rememberCoroutineScope()
    LaunchedEffect(lifecycle, session, sessionClient) {
        val client = sessionClient ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (session.fault.isEmpty()) {
                delay(15_000)
                if (session.busy.value || session.fault.isNotEmpty()) continue
                session.probing = true
                try {
                    withContext(Dispatchers.IO) { client.fetchDevices() }
                    session.confirmRead()
                } catch (error: java.io.IOException) {
                    session.failRead(error)
                } finally {
                    session.probing = false
                }
            }
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Panel, primary = Accent, onBackground = Color.White, onSurface = Color.White)) {
        Scaffold(containerColor = Bg, bottomBar = {
            NavigationBar(containerColor = Panel) {
                NavigationBarItem(selected == 0, { selected = 0 }, icon = { Icon(Icons.Default.Dashboard, null) }, label = { Text("الرئيسية") })
                NavigationBarItem(selected == 1, { selected = 1 }, icon = { Icon(Icons.Default.Devices, null) }, label = { Text("الأجهزة") })
                NavigationBarItem(selected == 2, { selected = 2 }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("الإعدادات") })
            }
        }) { padding ->
            when (selected) {
                0 -> Dashboard(padding, routerIp, { routerIp = it }, connection, details,
                    onTest = { scope.launch {
                        connection = "جاري الفحص..."
                        val result = checkRouter(routerIp)
                        connection = if (result.first) "يمكن الوصول للراوتر" else "تعذر الاتصال"
                        details = result.second
                    } },
                    onPing = { scope.launch { details = pingRouter(routerIp) } })
                1 -> DevicesScreen(padding, routerIp, session)
                else -> SettingsScreen(padding, routerIp)
            }
        }
    }
}

@Composable
private fun Dashboard(padding: PaddingValues, ip: String, onIp: (String) -> Unit, connection: String, details: String, onTest: () -> Unit, onPing: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 24.dp, bottom = 24.dp)) {
        item {
            Text("ROUTER CONTROL", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("لوحة التحكم", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("إدارة شبكة المنزل", color = Muted)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Router, null, tint = Accent, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Huawei HG8145V5", fontWeight = FontWeight.Bold)
                            Text(connection, color = Muted, fontSize = 12.sp)
                        }
                        Box(Modifier.size(9.dp).background(if (connection == "يمكن الوصول للراوتر") Accent else Color.Gray, RoundedCornerShape(50)))
                    }
                    OutlinedTextField(ip, onIp, label = { Text("عنوان الراوتر (IP)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(onTest, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Bg)) { Text("اختبار الاتصال") }
                    OutlinedButton(onPing, modifier = Modifier.fillMaxWidth()) { Text("اختبار Ping") }
                    Text(details, color = Muted, fontSize = 12.sp)
                }
            }
        }
        item {
            Text("نظرة عامة", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("الأجهزة", "—", "راجع صفحة الأجهزة", Modifier.weight(1f))
                MetricCard("استهلاك اليوم", "—", "غير متاح بعد", Modifier.weight(1f))
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF202A34))) {
                Text("افتح صفحة الأجهزة لإدارة قائمة حظر Wi-Fi.", Modifier.padding(14.dp), color = Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun MetricCard(title: String, value: String, subtitle: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = Muted, fontSize = 12.sp)
            Text(value, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun DevicesScreen(padding: PaddingValues, routerIp: String, session: RouterSession) {
    val context = LocalContext.current
    val devicePreferences = remember(context, routerIp) {
        DevicePreferences(context.getSharedPreferences("router_devices", Context.MODE_PRIVATE), routerIp)
    }
    var username by remember { mutableStateOf("admin") }
    var password by remember { mutableStateOf("") }
    val devices = session.devices
    var status by remember(session) { mutableStateOf(
        if (session.api == null) "سجّل الدخول لقراءة الأجهزة المتصلة." else "تم جلب ${session.devices.size} جهاز."
    ) }
    var busy by session.busy
    val api = session.api
    val loggedIn = api != null
    val canUseSession = !busy && !session.probing && session.fault.isEmpty()
    val filter = session.wifiFilter
    var filterStatus by remember { mutableStateOf("") }
    var blockTarget by remember { mutableStateOf<RouterDevice?>(null) }
    var unblockTarget by remember { mutableStateOf<WifiMacRule?>(null) }
    val internetFilter = session.internetFilter
    var internetStatus by remember { mutableStateOf("") }
    var pauseTarget by remember { mutableStateOf<RouterDevice?>(null) }
    var resumeTarget by remember { mutableStateOf<InternetMacRule?>(null) }
    var newDevices by remember(routerIp) { mutableStateOf<List<RouterDevice>>(emptyList()) }
    var timers by remember(routerIp) { mutableStateOf(devicePreferences.timers()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val scope = rememberCoroutineScope()

    fun showDevices(found: List<RouterDevice>) {
        session.devices = found
        val newlySeen = devicePreferences.recordDevices(found)
        if (newlySeen.isNotEmpty()) newDevices = (newDevices + newlySeen).distinctBy { it.mac }
    }

    suspend fun filterError(client: RouterApi, error: java.io.IOException): String {
        if (error is RouterReadException && error.accessDenied) {
            try {
                withContext(Dispatchers.IO) { client.fetchDevices() }
                session.confirmRead()
                return "قراءة الأجهزة نجحت، لكن الراوتر رفض قراءة قواعد الفلترة (HTTP ${error.status})."
            } catch (probeError: java.io.IOException) {
                session.failRead(probeError)
            }
        }
        return error.message ?: "تعذر قراءة حالة الفلترة."
    }

    fun updateFilter(request: suspend RouterApi.() -> WifiMacFilter, result: String? = null) {
        val client = api ?: return
        if (busy || session.probing || session.fault.isNotEmpty()) return
        busy = true
        scope.launch {
            try {
                session.wifiFilter = withContext(Dispatchers.IO) { client.request() }
                filterStatus = result.orEmpty()
                if (result != null) {
                    try {
                        showDevices(withContext(Dispatchers.IO) { client.fetchDevices() })
                    } catch (error: java.io.IOException) {
                        session.failRead(error)
                        filterStatus = "$result تعذر تحديث قائمة الأجهزة المتصلة."
                    }
                }
            } catch (error: java.io.IOException) {
                session.wifiFilter = null
                filterStatus = filterError(client, error)
            } finally {
                timers = devicePreferences.timers()
                busy = false
            }
        }
    }

    fun updateInternetFilter(request: suspend RouterApi.() -> InternetMacFilter, result: String = "") {
        val client = api ?: return
        if (busy || session.probing || session.fault.isNotEmpty()) return
        busy = true
        scope.launch {
            try {
                session.internetFilter = withContext(Dispatchers.IO) { client.request() }
                internetStatus = result
            } catch (error: java.io.IOException) {
                session.internetFilter = null
                internetStatus = filterError(client, error)
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(api, devicePreferences, timers.isNotEmpty()) {
        val client = api ?: return@LaunchedEffect
        if (timers.isEmpty()) return@LaunchedEffect
        var retryAt = 0L
        while (true) {
            now = System.currentTimeMillis()
            val due = timers.firstOrNull { it.expiresAt <= now }
            if (due != null && !busy && !session.probing && session.fault.isEmpty() && now >= retryAt) {
                busy = true
                try {
                    session.wifiFilter = withContext(Dispatchers.IO) {
                        val updated = client.unblockWifiDevice(due.rule)
                        devicePreferences.clear(due.rule)
                        updated
                    }
                    filterStatus = "انتهت مدة الحظر واتأكد فكه."
                } catch (error: java.io.IOException) {
                    filterError(client, error)
                    retryAt = System.currentTimeMillis() + 60_000L
                    filterStatus = "انتهت مدة الحظر، ولسه فك الحظر غير مؤكد. هنحاول تاني مع استمرار الجلسة."
                } finally {
                    timers = devicePreferences.timers()
                    busy = false
                }
            }
            delay(1000)
        }
    }

    val currentFilter = filter
    val wan = internetFilter
    pauseTarget?.let { device ->
        AlertDialog(
            onDismissRequest = { pauseTarget = null },
            title = { Text("إيقاف الإنترنت عن ${device.displayName}؟") },
            text = { Text("القاعدة تخص الإنترنت، والجهاز يفضل متصل بالـWi-Fi. اتأكد إنه مش جهاز الإدارة.") },
            confirmButton = {
                TextButton(onClick = {
                    pauseTarget = null
                    updateInternetFilter({ pauseInternet(device) }, "الراوتر أكد قاعدة إيقاف الإنترنت.")
                }) { Text("إيقاف الإنترنت") }
            },
            dismissButton = { TextButton(onClick = { pauseTarget = null }) { Text("إلغاء") } }
        )
    }
    resumeTarget?.let { rule ->
        AlertDialog(
            onDismissRequest = { resumeTarget = null },
            title = { Text("إزالة قاعدة الإنترنت؟") },
            text = { Text("${rule.deviceName.ifBlank { rule.mac }} · ${rule.mac}") },
            confirmButton = {
                TextButton(onClick = {
                    resumeTarget = null
                    updateInternetFilter({ resumeInternet(rule) }, "الراوتر أكد إزالة قاعدة الإنترنت.")
                }) { Text("إزالة القاعدة") }
            },
            dismissButton = { TextButton(onClick = { resumeTarget = null }) { Text("إلغاء") } }
        )
    }
    blockTarget?.let { device ->
        if (currentFilter != null) {
            BlockWifiDeviceDialog(device, currentFilter, onDismiss = { blockTarget = null }) { ssid, minutes ->
                blockTarget = null
                updateFilter({
                    if (minutes == null) blockWifiDevice(device, ssid) else {
                        blockWifiDevice(device, ssid) { rule ->
                            devicePreferences.schedule(TimedWifiBlock(rule, System.currentTimeMillis() + minutes * 60_000L))
                        }
                    }
                }, if (minutes == null) "اتأكد حظر الجهاز على الشبكة المختارة." else "اتأكد الحظر المؤقت لمدة $minutes دقيقة.")
            }
        }
    }
    unblockTarget?.let { rule ->
        AlertDialog(
            onDismissRequest = { unblockTarget = null },
            title = { Text("فك حظر الجهاز؟") },
            text = { Text("${rule.deviceName.ifBlank { rule.mac }} · ${rule.ssid}") },
            confirmButton = {
                TextButton(onClick = {
                    unblockTarget = null
                    updateFilter({
                        val updated = unblockWifiDevice(rule)
                        devicePreferences.clear(rule)
                        updated
                    }, "اتأكد حذف قاعدة الحظر من الراوتر.")
                }) { Text("فك الحظر") }
            },
            dismissButton = { TextButton(onClick = { unblockTarget = null }) { Text("إلغاء") } }
        )
    }
    Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("الأجهزة المتصلة", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("الراوتر: $routerIp", color = Muted, fontSize = 12.sp)
        if (!loggedIn) {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("تسجيل الدخول للراوتر", fontWeight = FontWeight.Bold)
                    OutlinedTextField(username, { username = it }, label = { Text("اسم المستخدم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(password, { password = it }, label = { Text("كلمة مرور الراوتر") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        scope.launch {
                            busy = true
                            status = "جاري إنشاء جلسة وتسجيل الدخول..."
                            try {
                                val client = RouterApi(routerIp)
                                showDevices(withContext(Dispatchers.IO) { client.login(username, password) })
                                session.api = client
                                session.confirmRead()
                                status = "تم جلب ${session.devices.size} جهاز."
                                password = ""
                                try {
                                    session.wifiFilter = withContext(Dispatchers.IO) { client.fetchWifiMacFilter() }
                                    filterStatus = ""
                                } catch (error: java.io.IOException) {
                                    filterStatus = filterError(client, error)
                                }
                                try {
                                    session.internetFilter = withContext(Dispatchers.IO) { client.fetchInternetMacFilter() }
                                    internetStatus = ""
                                } catch (error: java.io.IOException) {
                                    internetStatus = filterError(client, error)
                                }
                            } catch (error: Exception) {
                                status = error.message ?: "حدث خطأ غير متوقع."
                            } finally { busy = false }
                        }
                    }, enabled = !busy && username.isNotBlank() && password.isNotEmpty(), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Bg)) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("تسجيل الدخول وجلب الأجهزة")
                    }
                    Text("كلمة المرور لا تُحفظ؛ تُستخدم داخل الجلسة الحالية فقط.", color = Muted, fontSize = 11.sp)
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (session.fault.isEmpty()) "تم تسجيل الدخول" else "الجلسة غير صالحة", color = Accent, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                TextButton(enabled = !busy && !session.probing, onClick = {
                    if (busy || session.probing) return@TextButton
                    if (session.fault.isNotEmpty()) {
                        session.reset()
                        status = "سجّل الدخول للراوتر من جديد."
                        return@TextButton
                    }
                    scope.launch {
                        busy = true
                        try {
                            val client = api ?: return@launch
                            showDevices(withContext(Dispatchers.IO) { client.fetchDevices() })
                            session.confirmRead()
                            status = "تم تحديث القائمة: ${session.devices.size} جهاز."
                        } catch (error: Exception) {
                            if (error is java.io.IOException) session.failRead(error)
                            status = error.message ?: "تعذر تحديث القائمة."
                        } finally { busy = false }
                    }
                }) {
                    if (session.fault.isEmpty()) Icon(Icons.Default.Refresh, null)
                    Text(if (session.fault.isEmpty()) "تحديث" else "إعادة تسجيل الدخول")
                }
            }
        }
        Text(status, color = Muted, fontSize = 12.sp)
        if (loggedIn) Text(session.fault.ifEmpty { session.notice }, color = Muted, fontSize = 12.sp)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
            if (loggedIn) {
                if (newDevices.isNotEmpty()) {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                            Column(Modifier.padding(12.dp)) {
                                Text("أجهزة جديدة على الشبكة", color = Accent, fontWeight = FontWeight.Bold)
                                newDevices.forEach { Text("${it.displayName} · ${it.mac}", color = Muted, fontSize = 12.sp) }
                                TextButton(onClick = { newDevices = emptyList() }) { Text("تم") }
                            }
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("قواعد حظر Wi-Fi", color = Accent, modifier = Modifier.weight(1f))
                        TextButton(enabled = canUseSession, onClick = { updateFilter({ fetchWifiMacFilter() }) }) {
                            Text("تحديث القواعد")
                        }
                    }
                    if (filterStatus.isNotBlank()) Text(filterStatus, color = Muted, fontSize = 12.sp)
                    if (timers.isNotEmpty()) {
                        Text("فك الحظر المؤقت يتطلب بقاء صفحة الأجهزة مفتوحة والجلسة متصلة. لو خرجت، التطبيق هيحاول يفكّه بعد تسجيل الدخول تاني.", color = Muted, fontSize = 12.sp)
                    }
                    if (currentFilter?.blacklist == false) {
                        Text("الراوتر في وضع قائمة السماح. إدارة الحظر غير متاحة في هذا الوضع.", color = Muted)
                    } else if (currentFilter?.enabled == false) {
                        Text("فلترة Wi-Fi متوقفة.", color = Muted)
                    }
                }
                items(currentFilter?.rules.orEmpty(), key = { it.id }) { rule ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.deviceName.ifBlank { rule.mac })
                            Text("${rule.mac} · ${rule.ssid}", color = Muted, fontSize = 12.sp)
                            timers.firstOrNull { it.rule.id == rule.id && it.rule.mac == rule.mac && it.rule.ssid == rule.ssid }
                                ?.let { block ->
                                    val seconds = ((block.expiresAt - now).coerceAtLeast(0) + 999) / 1000
                                    Text(if (seconds == 0L) "بانتظار تأكيد الفك" else "فك تلقائي بعد ${seconds / 60}د ${seconds % 60}ث",
                                        color = Accent, fontSize = 12.sp)
                                }
                        }
                        TextButton(enabled = canUseSession && currentFilter?.blacklist == true,
                            onClick = { unblockTarget = rule }) { Text("فك الحظر") }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("قواعد إيقاف الإنترنت", color = Accent, modifier = Modifier.weight(1f))
                        TextButton(enabled = canUseSession, onClick = { updateInternetFilter({ fetchInternetMacFilter() }) }) {
                            Text("تحديث القواعد")
                        }
                    }
                    if (internetStatus.isNotBlank()) Text(internetStatus, color = Muted, fontSize = 12.sp)
                    if (wan?.blacklist == false) Text("فلترة الإنترنت في وضع قائمة السماح.", color = Muted)
                    if (wan?.enabled == false && wan.rules.isNotEmpty()) {
                        Text("الفلترة متوقفة وتوجد قواعد محفوظة. راجع القواعد قبل تفعيلها.", color = Muted, fontSize = 12.sp)
                    }
                }
                items(wan?.rules.orEmpty(), key = { it.id }) { rule ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.deviceName.ifBlank { rule.mac })
                            Text(rule.mac, color = Muted, fontSize = 12.sp)
                        }
                        TextButton(enabled = canUseSession && wan?.blacklist == true, onClick = { resumeTarget = rule }) {
                            Text(if (wan?.enabled == true) "استعادة الإنترنت" else "إزالة القاعدة")
                        }
                    }
                }
            }
            items(devices) { device ->
                val mac = WifiMacFilterPage.normalizeMac(device.mac)
                val canManage = canUseSession && device.ip != routerIp && mac != null
                val canBlock = canManage && currentFilter?.blacklist == true
                val canPause = canManage && wan?.blacklist == true && (wan.enabled || wan.rules.all { it.mac == mac })
                DeviceCard(
                    device,
                    if (canBlock) ({ blockTarget = device }) else null,
                    if (canPause) ({ pauseTarget = device }) else null
                )
            }
        }
    }
}

@Composable
private fun BlockWifiDeviceDialog(
    device: RouterDevice,
    filter: WifiMacFilter,
    onDismiss: () -> Unit,
    onConfirm: (String, Int?) -> Unit
) {
    var selectedSsid by remember(device.mac) { mutableStateOf<String?>(null) }
    var minutes by remember(device.mac) { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("حظر ${device.displayName} من Wi-Fi؟") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(device.mac)
                Text("اختار شبكة الجهاز. اتأكد إن الجهاز المختار مش جهاز إدارة الراوتر.")
                if (!filter.enabled) Text("الحظر ممكن يفعّل قائمة حظر Wi-Fi على الراوتر.")
                for (ssid in filter.networks) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selectedSsid == ssid, onClick = { selectedSsid = ssid })
                        Text(ssid)
                    }
                }
                Text("مدة الحظر")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(null to "دائم", 15 to "١٥ دقيقة", 60 to "ساعة").forEach { (value, label) ->
                        FilterChip(selected = minutes == value, onClick = { minutes = value }, label = { Text(label) })
                    }
                }
                if (minutes != null) Text("اترك صفحة الأجهزة مفتوحة لحد ما التطبيق يأكد فك الحظر.", color = Muted, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = selectedSsid != null, onClick = { selectedSsid?.let { onConfirm(it, minutes) } }) {
                Text("حظر")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun DeviceCard(device: RouterDevice, onBlock: (() -> Unit)?, onPauseInternet: (() -> Unit)?) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Devices, null, tint = Accent)
                Spacer(Modifier.width(9.dp))
                Text(device.displayName, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(device.interfaceType.ifBlank { "—" }, color = Accent, fontSize = 11.sp)
            }
            Text("IP: ${device.ip}", color = Muted, fontSize = 12.sp)
            Text("MAC: ${device.mac}", color = Muted, fontSize = 12.sp)
            Text("مصدر العنوان: ${device.addressSource} • النوع: ${device.deviceType.ifBlank { "—" }}", color = Muted, fontSize = 11.sp)
            if (onBlock != null) TextButton(onClick = onBlock) { Text("حظر من Wi-Fi") }
            if (onPauseInternet != null) TextButton(onClick = onPauseInternet) { Text("إيقاف الإنترنت") }
        }
    }
}

@Composable
private fun SettingsScreen(padding: PaddingValues, routerIp: String) {
    Column(Modifier.fillMaxSize().padding(padding).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("الإعدادات", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("إعداد الاتصال", fontWeight = FontWeight.Bold)
                Text("عنوان الراوتر: $routerIp", color = Muted)
                Text("الراوتر المستهدف: Huawei EchoLife HG8145V5", color = Muted)
                Divider(color = Color(0xFF394452))
                Text("الأمان", fontWeight = FontWeight.Bold)
                Text("كلمة المرور لا يتم حفظها في هذه النسخة.", color = Muted)
            }
        }
    }
}

private suspend fun checkRouter(host: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
    try {
        val cleanHost = host.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        val conn = (URL("http://$cleanHost").openConnection() as HttpURLConnection).apply {
            connectTimeout = 3500; readTimeout = 3500; requestMethod = "GET"; instanceFollowRedirects = true
        }
        val code = conn.responseCode
        conn.disconnect()
        true to "تم الوصول إلى واجهة الراوتر. HTTP $code"
    } catch (e: Exception) {
        false to "فشل الوصول: ${e.localizedMessage ?: "تحقق من اتصال الهاتف وعنوان IP."}"
    }
}

private suspend fun pingRouter(host: String): String = withContext(Dispatchers.IO) {
    try {
        val cleanHost = host.trim().removePrefix("http://").removePrefix("https://").substringBefore("/")
        val start = System.nanoTime()
        val reachable = java.net.InetAddress.getByName(cleanHost).isReachable(2500)
        val ms = (System.nanoTime() - start) / 1_000_000
        if (reachable) "الراوتر يستجيب. زمن تقريبي: ${ms} ms"
        else "لم يصل رد ICMP خلال المهلة. قد يمنع الراوتر هذا النوع من الاختبار."
    } catch (e: Exception) { "تعذر تنفيذ الاختبار: ${e.localizedMessage}" }
}
