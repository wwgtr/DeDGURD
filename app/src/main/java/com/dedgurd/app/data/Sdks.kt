package com.dedgurd.app.data

/**
 * كشف مكتبات التتبع والإعلانات المدمجة داخل التطبيق نفسه (حتى لو ما اتصلت بعد)،
 * عن طريق أسماء مكونات التطبيق (Activities / Services / Receivers / Providers).
 */
object Sdks {
    data class Sdk(val name: String, val category: String, val tracker: Boolean = true)

    private val list: List<Pair<String, Sdk>> = listOf(
        "com.google.android.gms.ads" to Sdk("Google AdMob", Trackers.ADS),
        "com.google.android.gms.measurement" to Sdk("Google Analytics (Firebase)", Trackers.ANALYTICS),
        "com.google.firebase.analytics" to Sdk("Firebase Analytics", Trackers.ANALYTICS),
        "com.google.firebase.crashlytics" to Sdk("Firebase Crashlytics", Trackers.CRASH),
        "com.crashlytics" to Sdk("Crashlytics", Trackers.CRASH),
        "com.google.firebase.messaging" to Sdk("Firebase Messaging", Trackers.PUSH, false),
        "com.google.firebase.perf" to Sdk("Firebase Performance", Trackers.ANALYTICS),
        "com.google.firebase.inappmessaging" to Sdk("Firebase In-App Messaging", Trackers.MARKETING),
        "com.google.firebase.dynamiclinks" to Sdk("Firebase Dynamic Links", Trackers.MARKETING),
        "com.google.ads" to Sdk("Google Ads", Trackers.ADS),
        "com.google.android.ads" to Sdk("Google Ads", Trackers.ADS),
        "com.facebook.ads" to Sdk("Meta Audience Network", Trackers.ADS),
        "com.facebook.FacebookActivity" to Sdk("Facebook SDK", Trackers.ANALYTICS),
        "com.facebook.internal" to Sdk("Facebook SDK", Trackers.ANALYTICS),
        "com.facebook.FacebookContentProvider" to Sdk("Facebook SDK", Trackers.ANALYTICS),
        "com.facebook.CustomTab" to Sdk("Facebook Login", Trackers.SOCIAL),
        "com.facebook.appevents" to Sdk("Facebook Analytics", Trackers.ANALYTICS),
        "com.appsflyer" to Sdk("AppsFlyer", Trackers.MARKETING),
        "com.adjust.sdk" to Sdk("Adjust", Trackers.MARKETING),
        "io.branch" to Sdk("Branch", Trackers.MARKETING),
        "com.kochava" to Sdk("Kochava", Trackers.MARKETING),
        "com.singular" to Sdk("Singular", Trackers.MARKETING),
        "com.onesignal" to Sdk("OneSignal", Trackers.PUSH),
        "com.pushwoosh" to Sdk("Pushwoosh", Trackers.PUSH),
        "com.urbanairship" to Sdk("Airship", Trackers.MARKETING),
        "com.batch.android" to Sdk("Batch", Trackers.PUSH),
        "com.clevertap" to Sdk("CleverTap", Trackers.MARKETING),
        "com.moengage" to Sdk("MoEngage", Trackers.MARKETING),
        "com.braze" to Sdk("Braze", Trackers.MARKETING),
        "com.appboy" to Sdk("Braze", Trackers.MARKETING),
        "com.leanplum" to Sdk("Leanplum", Trackers.MARKETING),
        "com.useinsider" to Sdk("Insider", Trackers.MARKETING),
        "com.mixpanel" to Sdk("Mixpanel", Trackers.ANALYTICS),
        "com.amplitude" to Sdk("Amplitude", Trackers.ANALYTICS),
        "com.segment" to Sdk("Segment", Trackers.ANALYTICS),
        "com.flurry" to Sdk("Flurry", Trackers.ANALYTICS),
        "com.microsoft.appcenter" to Sdk("App Center", Trackers.ANALYTICS),
        "com.yandex.metrica" to Sdk("Yandex AppMetrica", Trackers.ANALYTICS),
        "io.appmetrica" to Sdk("Yandex AppMetrica", Trackers.ANALYTICS),
        "com.yandex.mobile.ads" to Sdk("Yandex Ads", Trackers.ADS),
        "com.huawei.hms.analytics" to Sdk("Huawei Analytics", Trackers.ANALYTICS),
        "com.huawei.hms.ads" to Sdk("Huawei Ads", Trackers.ADS),
        "com.xiaomi.mipush" to Sdk("Xiaomi Push", Trackers.PUSH),
        "com.xiaomi.push" to Sdk("Xiaomi Push", Trackers.PUSH),
        "io.sentry" to Sdk("Sentry", Trackers.CRASH),
        "com.bugsnag" to Sdk("Bugsnag", Trackers.CRASH),
        "com.instabug" to Sdk("Instabug", Trackers.CRASH),
        "com.smartlook" to Sdk("Smartlook (تسجيل الشاشة)", Trackers.ANALYTICS),
        "com.uxcam" to Sdk("UXCam (تسجيل الشاشة)", Trackers.ANALYTICS),
        "com.newrelic" to Sdk("New Relic", Trackers.ANALYTICS),
        "com.datadog" to Sdk("Datadog", Trackers.ANALYTICS),
        "com.applovin" to Sdk("AppLovin", Trackers.ADS),
        "com.unity3d.ads" to Sdk("Unity Ads", Trackers.ADS),
        "com.unity3d.services" to Sdk("Unity Ads", Trackers.ADS),
        "com.ironsource" to Sdk("ironSource", Trackers.ADS),
        "com.mbridge" to Sdk("Mintegral", Trackers.ADS),
        "com.mintegral" to Sdk("Mintegral", Trackers.ADS),
        "com.bytedance.sdk.openadsdk" to Sdk("Pangle (TikTok Ads)", Trackers.ADS),
        "com.pangle" to Sdk("Pangle (TikTok Ads)", Trackers.ADS),
        "com.bytedance.applog" to Sdk("ByteDance AppLog", Trackers.ANALYTICS),
        "com.tiktok" to Sdk("TikTok SDK", Trackers.ANALYTICS),
        "com.vungle" to Sdk("Vungle", Trackers.ADS),
        "com.chartboost" to Sdk("Chartboost", Trackers.ADS),
        "com.inmobi" to Sdk("InMobi", Trackers.ADS),
        "com.adcolony" to Sdk("AdColony", Trackers.ADS),
        "com.tapjoy" to Sdk("Tapjoy", Trackers.ADS),
        "com.fyber" to Sdk("Fyber", Trackers.ADS),
        "com.inner_active" to Sdk("Fyber", Trackers.ADS),
        "com.startapp" to Sdk("Start.io", Trackers.ADS),
        "com.criteo" to Sdk("Criteo", Trackers.ADS),
        "com.smaato" to Sdk("Smaato", Trackers.ADS),
        "com.yahoo.ads" to Sdk("Yahoo Ads", Trackers.ADS),
        "com.verizon.ads" to Sdk("Yahoo Ads", Trackers.ADS),
        "net.pubnative" to Sdk("PubNative", Trackers.ADS),
        "com.my.target" to Sdk("myTarget", Trackers.ADS),
        "sg.bigo.ads" to Sdk("Bigo Ads", Trackers.ADS),
        "com.amazon.device.ads" to Sdk("Amazon Ads", Trackers.ADS),
        "com.snap.kit" to Sdk("Snap Kit", Trackers.SOCIAL),
        "com.snapchat.kit" to Sdk("Snap Kit", Trackers.SOCIAL),
        "com.twitter.sdk" to Sdk("Twitter Kit", Trackers.SOCIAL),
        "com.truecaller.android.sdk" to Sdk("Truecaller SDK", Trackers.ANALYTICS),
        "com.tencent.bugly" to Sdk("Tencent Bugly", Trackers.CRASH),
        "com.umeng" to Sdk("Umeng", Trackers.ANALYTICS),
        "com.baidu.mobads" to Sdk("Baidu Ads", Trackers.ADS),
        "com.qq.e" to Sdk("Tencent Ads (GDT)", Trackers.ADS),
        "com.kwad" to Sdk("Kuaishou Ads", Trackers.ADS)
    ).sortedByDescending { it.first.length }

    fun detect(componentNames: Collection<String>): List<Sdk> {
        val out = LinkedHashMap<String, Sdk>()
        for (n in componentNames) {
            for ((p, s) in list) if (n.startsWith(p)) { out.putIfAbsent(s.name, s); break }
        }
        return out.values.toList()
    }
}
