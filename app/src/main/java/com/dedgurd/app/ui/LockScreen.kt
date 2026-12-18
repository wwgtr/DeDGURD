package com.dedgurd.app.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.dedgurd.app.data.Prefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** حالة القفل: يبقى مفتوح لحد ما التطبيق يروح للخلفية أكثر من 30 ثانية. */
object AppLock {
    var unlocked by mutableStateOf(false)
    private var backgroundAt = 0L
    fun onStop() { backgroundAt = System.currentTimeMillis() }
    fun onStart() { if (backgroundAt > 0 && System.currentTimeMillis() - backgroundAt > 30_000) unlocked = false }
    fun needed() = Prefs.pinSet() && Prefs.lockOnLaunch && !unlocked
}

fun biometricAvailable(ctx: android.content.Context) = runCatching {
    BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
        BiometricManager.BIOMETRIC_SUCCESS
}.getOrDefault(false)

fun askBiometric(act: FragmentActivity, title: String, onOk: () -> Unit) {
    runCatching {
        val prompt = BiometricPrompt(act, ContextCompat.getMainExecutor(act), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { onOk() }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setNegativeButtonText("استخدم الرمز")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK).build())
    }
}

/** لوحة أرقام مع نقاط وحركة اهتزاز عند الخطأ. يرجع الرمز لما يكتمل أو يضغط تأكيد. */
@Composable
fun PinPad(title: String, sub: String?, minLen: Int = 4, maxLen: Int = 8, error: String?, allowBio: Boolean,
           onBio: () -> Unit, onSubmit: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(error) {
        if (error != null) { pin = ""; repeat(3) { shake.animateTo(14f); shake.animateTo(-14f) }; shake.animateTo(0f) }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text(title, color = TextHi, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        if (sub != null) Text(sub, color = TextLo, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(22.dp))
        Row(Modifier.offset(x = shake.value.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(maxOf(minLen, pin.length)) { i ->
                Box(Modifier.size(16.dp).clip(CircleShape).background(if (i < pin.length) Mint else Surface2)
                    .border(1.dp, if (i < pin.length) Mint else Line, CircleShape))
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(error ?: " ", color = Danger, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "bio", "0", "del")
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                row.forEach { k ->
                    Box(Modifier.size(74.dp).clip(CircleShape)
                        .background(if (k.length == 1) Surface1 else Color.Transparent)
                        .then(if (k.length == 1) Modifier.border(1.dp, Line, CircleShape) else Modifier)
                        .clickable {
                            when (k) {
                                "del" -> pin = pin.dropLast(1)
                                "bio" -> if (allowBio) onBio() else if (pin.length >= minLen) onSubmit(pin)
                                else -> if (pin.length < maxLen) { pin += k; if (pin.length == maxLen) scope.launch { onSubmit(pin) } }
                            }
                        }, contentAlignment = Alignment.Center) {
                        when (k) {
                            "del" -> Icon(Icons.Rounded.Backspace, null, tint = TextLo)
                            "bio" -> if (allowBio) Icon(Icons.Rounded.Fingerprint, null, tint = Mint, modifier = Modifier.size(32.dp))
                                     else Icon(Icons.Rounded.Check, null, tint = if (pin.length >= minLen) Mint else TextLo)
                            else -> Text(k, color = TextHi, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }
        if (allowBio) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { if (pin.length >= minLen) onSubmit(pin) }, enabled = pin.length >= minLen) { Text("تأكيد") }
        }
    }
}

@Composable
fun LockScreen() {
    val ctx = LocalContext.current
    val act = ctx as? FragmentActivity
    var error by remember { mutableStateOf<String?>(null) }
    var until by remember { mutableLongStateOf(Prefs.pinLockedUntil()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val bio = Prefs.biometric && biometricAvailable(ctx) && act != null
    LaunchedEffect(Unit) { if (bio) askBiometric(act!!, "افتح DeDGURD") { AppLock.unlocked = true } }
    LaunchedEffect(until) { while (until > System.currentTimeMillis()) { now = System.currentTimeMillis(); delay(500) }; now = System.currentTimeMillis() }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Mint.copy(alpha = 0.08f), Bg))), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Mint, Cyan))), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Lock, null, tint = Bg, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(20.dp))
            val locked = until > now
            PinPad("DeDGURD مقفول", if (locked) "محاولات كثيرة. انتظر ${(until - now) / 1000 + 1} ثانية" else "اكتب الرمز",
                error = error, allowBio = bio, onBio = { act?.let { askBiometric(it, "افتح DeDGURD") { AppLock.unlocked = true } } }) { pin ->
                if (Prefs.pinLockedUntil() > 0) { until = Prefs.pinLockedUntil(); error = "مقفول مؤقتاً"; return@PinPad }
                if (Prefs.checkPin(pin)) { AppLock.unlocked = true; error = null }
                else { until = Prefs.pinLockedUntil(); error = "رمز غلط (${Prefs.pinFails()} محاولة)" + if (error != null) " " else "" }
            }
        }
    }
}

/** نافذة تعيين أو تغيير الرمز: مرتين للتأكيد. */
@Composable
fun PinSetupDialog(onDone: (String?) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Dialog(onDismiss = { onDone(null) }) {
        PinPad(if (first == null) "رمز جديد (4 لـ 8 أرقام)" else "أعد كتابة الرمز", null, error = error, allowBio = false, onBio = {}) { pin ->
            if (first == null) { first = pin; error = null }
            else if (pin == first) onDone(pin)
            else { first = null; error = "الرمزين مو متطابقين، عيد من جديد" }
        }
    }
}

/** نافذة تأكيد بالرمز قبل عملية حساسة (إيقاف الحماية، إزالة الرمز). */
@Composable
fun PinConfirmDialog(title: String, onResult: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val act = ctx as? FragmentActivity
    var error by remember { mutableStateOf<String?>(null) }
    val bio = Prefs.biometric && biometricAvailable(ctx) && act != null
    Dialog(onDismiss = { onResult(false) }) {
        PinPad(title, "اكتب الرمز للتأكيد", error = error, allowBio = bio, onBio = { act?.let { askBiometric(it, title) { onResult(true) } } }) { pin ->
            if (Prefs.checkPin(pin)) onResult(true) else error = if (Prefs.pinLockedUntil() > 0) "مقفول مؤقتاً" else "رمز غلط"
        }
    }
}

@Composable
private fun Dialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Box(Modifier.clip(RoundedCornerShape(28.dp)).background(Surface1).border(1.dp, Line, RoundedCornerShape(28.dp)).padding(vertical = 24.dp, horizontal = 12.dp)) {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) { content() }
        }
    }
}
