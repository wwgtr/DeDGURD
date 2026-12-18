package com.dedgurd.app.data

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat

/** حالة النظام عبر الواجهات العامة فقط، وكل استدعاء محمي من الأخطاء. */
object SystemState {
    fun accessibilityPkgs(ctx: Context): Set<String> = runCatching {
        ctx.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .mapNotNull { it.resolveInfo?.serviceInfo?.packageName }.toSet()
    }.getOrDefault(emptySet())

    fun notificationListenerPkgs(ctx: Context): Set<String> =
        runCatching { NotificationManagerCompat.getEnabledListenerPackages(ctx) }.getOrDefault(emptySet())

    fun adminPkgs(ctx: Context): Set<String> = runCatching {
        ctx.getSystemService(DevicePolicyManager::class.java).activeAdmins?.map { it.packageName }?.toSet() ?: emptySet()
    }.getOrDefault(emptySet())

    fun keyboardPkg(ctx: Context): String? = runCatching {
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
    }.getOrNull()

    fun smsPkg(ctx: Context): String? = runCatching { Telephony.Sms.getDefaultSmsPackage(ctx) }.getOrNull()

    fun dialerPkg(ctx: Context): String? = runCatching { ctx.getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull()
}
