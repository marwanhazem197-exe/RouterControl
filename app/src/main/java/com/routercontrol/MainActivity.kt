package com.routercontrol

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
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
        setContent { RouterControlApp() }
    }
}

@Composable
fun RouterControlApp() {
    var routerIp by remember { mutableStateOf("192.168.1.1") }
    var connection by remember { mutableStateOf("غير متصل") }
    var details by remember { mutableStateOf("أدخل عنوان الراوتر واضغط اختبار الاتصال.") }
    var selected by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Panel, primary = Accent,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(containerColor = Bg, bottomBar = {
            NavigationBar(containerColor = Panel) {
                NavigationBarItem(selected == 0, { selected = 0 }, icon = { Icon(Icons.Default.Dashboard, null) }, label = { Text("الرئيسية") })
                NavigationBarItem(selected == 1, { selected = 1 }, icon = { Icon(Icons.Default.Devices, null) }, label = { Text("الأجهزة") })
                NavigationBarItem(selected == 2, { selected = 2 }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("الإعدادات") })
            }
        }) { padding ->
            when (selected) {
                0 -> Dashboard(
                    padding, routerIp, { routerIp = it }, connection, details,
                    onTest = {
                        scope.launch {
                            connection = "جاري الفحص..."
                            val result = checkRouter(routerIp)
                            connection = if (result.first) "يمكن الوصول للراوتر" else "تعذر الاتصال"
                            details = result.second
                        }
                    },
                    onPing = {
                        scope.launch {
                            details = pingRouter(routerIp)
                        }
                    }
                )
                1 -> DevicesScreen(padding)
                else -> SettingsScreen(padding)
            }
        }
    }
}

@Composable
private fun Dashboard(
    padding: PaddingValues, ip: String, onIp: (String) -> Unit,
    connection: String, details: String, onTest: () -> Unit, onPing: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 24.dp, bottom = 24.dp)
    ) {
        item {
            Text("ROUTER CONTROL", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text("لوحة التحكم", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("إدارة شبكة المنزل", color = Muted, fontSize = 14.sp)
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
                    OutlinedTextField(
                        value = ip, onValueChange = onIp, label = { Text("عنوان الراوتر (IP)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Accent, focusedLabelColor = Accent,
                            unfocusedBorderColor = Color(0xFF394452), focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                    Button(onClick = onTest, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Bg)) {
                        Icon(Icons.Default.Link, null); Spacer(Modifier.width(8.dp)); Text("اختبار الاتصال")
                    }
                    OutlinedButton(onClick = onPing, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.NetworkPing, null); Spacer(Modifier.width(8.dp)); Text("اختبار Ping")
                    }
                    Text(details, color = Muted, fontSize = 12.sp)
                }
            }
        }
        item {
            Text("نظرة عامة", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("الأجهزة", "—", "بانتظار ربط واجهة الراوتر", Modifier.weight(1f))
                MetricCard("استهلاك اليوم", "—", "غير متاح بعد", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("تحميل", "—", "يتطلب بيانات الراوتر", Modifier.weight(1f))
                MetricCard("رفع", "—", "يتطلب بيانات الراوتر", Modifier.weight(1f))
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF202A34))) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, null, tint = Accent)
                    Spacer(Modifier.width(10.dp))
                    Text("هذه نسخة تأسيسية. اختبار الوصول وPing يعملان، أما التحكم بالأجهزة والإحصائيات فيحتاجان تحليل واجهة Firmware الراوتر أولاً.", color = Muted, fontSize = 12.sp)
                }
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
private fun DevicesScreen(padding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(padding).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("الأجهزة المتصلة", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(18.dp)) {
                Icon(Icons.Default.Devices, tint = Accent, contentDescription = null, modifier = Modifier.size(32.dp))
                Spacer(Modifier.height(10.dp))
                Text("لم يتم ربط قائمة الأجهزة بعد", fontWeight = FontWeight.Bold)
                Text("سيتم تفعيل اكتشاف الأجهزة والحظر بعد تحديد طريقة المصادقة وواجهات HG8145V5 على إصدار Firmware الموجود لديك.", color = Muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SettingsScreen(padding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(padding).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("الإعدادات", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("إعداد الاتصال", fontWeight = FontWeight.Bold)
                Text("العنوان الافتراضي: 192.168.1.1", color = Muted)
                Text("الراوتر المستهدف: Huawei EchoLife HG8145V5", color = Muted)
                Divider(color = Color(0xFF394452))
                Text("الأمان", fontWeight = FontWeight.Bold)
                Text("لن يتم حفظ كلمة مرور الراوتر في هذه النسخة التأسيسية.", color = Muted)
            }
        }
    }
}

private suspend fun checkRouter(host: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
    try {
        val cleanHost = host.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        val url = URL("http://$cleanHost")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 3500
            readTimeout = 3500
            requestMethod = "GET"
            instanceFollowRedirects = true
        }
        val code = conn.responseCode
        conn.disconnect()
        true to "تم الوصول إلى واجهة الراوتر. HTTP $code"
    } catch (e: Exception) {
        false to "فشل الوصول: ${e.localizedMessage ?: "تحقق من اتصال الهاتف بشبكة الراوتر وعنوان IP."}"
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
    } catch (e: Exception) {
        "تعذر تنفيذ الاختبار: ${e.localizedMessage}"
    }
}
