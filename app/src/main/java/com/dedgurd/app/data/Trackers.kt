package com.dedgurd.app.data

/** الجهة المالكة للنطاق ونوعها. */
data class Company(val name: String, val category: String, val tracker: Boolean)

/**
 * كتالوج النطاقات المعروفة: من يملكها وشنو وظيفتها.
 * المطابقة على آخر جزء من النطاق (مثلاً a.b.doubleclick.net -> doubleclick.net).
 */
object Trackers {
    const val ADS = "إعلانات"
    const val ANALYTICS = "تحليلات وتتبع"
    const val MARKETING = "تسويق وإسناد"
    const val CRASH = "تقارير أعطال"
    const val PUSH = "إشعارات"
    const val SOCIAL = "تواصل اجتماعي"
    const val SERVICE = "خدمة"
    const val CDN = "شبكة توزيع محتوى"
    const val SYSTEM = "نظام"
    const val FINGERPRINT = "بصمة الجهاز"

    private val map = HashMap<String, Company>()

    private fun t(company: String, cat: String, vararg d: String) { val c = Company(company, cat, true); d.forEach { map[it] = c } }
    private fun s(company: String, cat: String, vararg d: String) { val c = Company(company, cat, false); d.forEach { map[it] = c } }

    init {
        // ---------------- Google
        t("Google Ads", ADS, "doubleclick.net", "googlesyndication.com", "googleadservices.com", "admob.com",
            "adservice.google.com", "pagead2.googlesyndication.com", "googletagservices.com", "2mdn.net", "ads.google.com")
        t("Google Analytics", ANALYTICS, "google-analytics.com", "googletagmanager.com", "analytics.google.com", "ssl.google-analytics.com")
        t("Firebase Analytics", ANALYTICS, "app-measurement.com", "firebaselogging-pa.googleapis.com",
            "firebaseinstallations.googleapis.com", "firebaseremoteconfig.googleapis.com", "firebase-settings.crashlytics.com")
        t("Firebase Crashlytics", CRASH, "crashlytics.com", "crashlyticsreports-pa.googleapis.com")
        s("Google", SERVICE, "google.com", "googleapis.com", "gstatic.com", "googleusercontent.com", "gvt1.com", "gvt2.com",
            "android.com", "googleplay.com", "play.googleapis.com", "ggpht.com", "google.iq")
        s("Google Push (FCM)", PUSH, "mtalk.google.com", "fcm.googleapis.com", "android.clients.google.com", "firebaseio.com")
        s("YouTube", SERVICE, "youtube.com", "googlevideo.com", "ytimg.com", "youtu.be", "youtube-nocookie.com")
        t("Google Play Integrity", FINGERPRINT, "playintegrity.googleapis.com")
        // ---------------- Meta
        t("Facebook SDK", ANALYTICS, "graph.facebook.com", "connect.facebook.net", "b-graph.facebook.com", "graph.instagram.com")
        t("Meta Audience Network", ADS, "an.facebook.com", "facebook.net", "ads.facebook.com")
        s("Facebook", SOCIAL, "facebook.com", "fbcdn.net", "fb.com", "fbsbx.com", "messenger.com", "m.me")
        s("Instagram", SOCIAL, "instagram.com", "cdninstagram.com", "i.instagram.com")
        s("WhatsApp", SOCIAL, "whatsapp.net", "whatsapp.com", "wa.me")
        s("Threads", SOCIAL, "threads.net")
        // ---------------- ByteDance / TikTok
        t("TikTok Analytics", ANALYTICS, "analytics.tiktok.com", "log.tiktokv.com", "mon.tiktokv.com", "log16-normal-c-useast1a.tiktokv.com",
            "applog.tiktokv.com", "mon.byteoversea.com", "log.byteoversea.com")
        t("TikTok Ads / Pangle", ADS, "ads.tiktok.com", "business-api.tiktok.com", "pangle.io", "pangleglobal.com",
            "pangolin-sdk-toutiao.com", "byteoversea.com", "ibytedtos.com", "isnssdk.com")
        s("TikTok", SOCIAL, "tiktok.com", "tiktokv.com", "tiktokcdn.com", "tiktokcdn-us.com", "musical.ly", "byteimg.com", "ttwstatic.com")
        // ---------------- إسناد وتسويق
        t("AppsFlyer", MARKETING, "appsflyer.com", "appsflyersdk.com", "onelink.me")
        t("Adjust", MARKETING, "adjust.com", "adjust.io", "adj.st", "adjust.world")
        t("Branch", MARKETING, "branch.io", "app.link", "bnc.lt")
        t("Kochava", MARKETING, "kochava.com")
        t("Singular", MARKETING, "singular.net", "sng.link")
        t("Airship", MARKETING, "urbanairship.com", "airship.com")
        t("CleverTap", MARKETING, "clevertap.com", "wzrkt.com", "clevertap-prod.com")
        t("MoEngage", MARKETING, "moengage.com")
        t("Braze", MARKETING, "braze.com", "appboy.com", "braze.eu")
        t("Leanplum", MARKETING, "leanplum.com")
        t("Iterable", MARKETING, "iterable.com")
        t("Insider", MARKETING, "useinsider.com", "api.useinsider.com")
        t("OneSignal", PUSH, "onesignal.com", "os.tc")
        t("Pushwoosh", PUSH, "pushwoosh.com")
        // ---------------- تحليلات
        t("Mixpanel", ANALYTICS, "mixpanel.com", "mxpnl.com")
        t("Amplitude", ANALYTICS, "amplitude.com")
        t("Segment", ANALYTICS, "segment.io", "segment.com")
        t("Flurry (Yahoo)", ANALYTICS, "flurry.com")
        t("Microsoft App Center", ANALYTICS, "appcenter.ms", "in.appcenter.ms")
        t("Yandex AppMetrica", ANALYTICS, "appmetrica.yandex.com", "appmetrica.yandex.net", "mc.yandex.ru", "report.appmetrica.yandex.net")
        t("Hotjar", ANALYTICS, "hotjar.com", "hotjar.io")
        t("Smartlook", ANALYTICS, "smartlook.com", "smartlook.cloud")
        t("UXCam", ANALYTICS, "uxcam.com")
        t("Heap", ANALYTICS, "heapanalytics.com")
        t("comScore", ANALYTICS, "scorecardresearch.com", "comscore.com")
        t("Quantcast", ANALYTICS, "quantserve.com", "quantcount.com")
        t("New Relic", ANALYTICS, "newrelic.com", "nr-data.net")
        t("Datadog", ANALYTICS, "datadoghq.com", "datadoghq.eu", "browser-intake-datadoghq.com")
        t("Xiaomi Analytics", ANALYTICS, "data.mistat.xiaomi.com", "tracking.miui.com", "sdkconfig.ad.xiaomi.com", "data.mistat.intl.xiaomi.com")
        t("Huawei Analytics", ANALYTICS, "metrics.data.hicloud.com", "metrics1.data.hicloud.com", "logservice.hicloud.com")
        t("Samsung Analytics", ANALYTICS, "samsung-analytics.com", "dc.di.atlas.samsung.com")
        t("Snap Pixel", ANALYTICS, "tr.snapchat.com", "sc-static.net")
        t("X (Twitter) Ads", ADS, "ads-twitter.com", "ads-api.twitter.com", "analytics.twitter.com", "static.ads-twitter.com")
        t("LinkedIn Insight", ANALYTICS, "px.ads.linkedin.com", "snap.licdn.com")
        t("Pinterest Tag", ANALYTICS, "ct.pinterest.com")
        // ---------------- أعطال
        t("Sentry", CRASH, "sentry.io", "sentry-cdn.com")
        t("Bugsnag", CRASH, "bugsnag.com")
        t("Instabug", CRASH, "instabug.com")
        t("Embrace", CRASH, "embrace.io")
        // ---------------- شبكات إعلانات
        t("AppLovin", ADS, "applovin.com", "applvn.com", "applovin.net")
        t("Unity Ads", ADS, "unityads.unity3d.com", "auction.unityads.unity3d.com", "config.unityads.unity3d.com", "unity3d.com")
        t("ironSource", ADS, "ironsrc.com", "ironsrc.mobi", "supersonicads.com", "ironsource.mobi")
        t("Vungle (Liftoff)", ADS, "vungle.com", "liftoff.io")
        t("Chartboost", ADS, "chartboost.com")
        t("InMobi", ADS, "inmobi.com", "inmobicdn.net")
        t("MoPub", ADS, "mopub.com")
        t("AdColony", ADS, "adcolony.com")
        t("Tapjoy", ADS, "tapjoy.com", "tapjoyads.com")
        t("Digital Turbine (Fyber)", ADS, "fyber.com", "inner-active.mobi")
        t("Mintegral", ADS, "mintegral.com", "rayjump.com", "mtgglobals.com")
        t("Start.io", ADS, "startappservice.com", "startapp.com")
        t("Criteo", ADS, "criteo.com", "criteo.net")
        t("Taboola", ADS, "taboola.com")
        t("Outbrain", ADS, "outbrain.com")
        t("Amazon Ads", ADS, "amazon-adsystem.com", "aax.amazon-adsystem.com")
        t("Xandr (Microsoft)", ADS, "adnxs.com")
        t("PubMatic", ADS, "pubmatic.com")
        t("Magnite", ADS, "rubiconproject.com")
        t("OpenX", ADS, "openx.net")
        t("Smaato", ADS, "smaato.net")
        t("The Trade Desk", ADS, "adsrvr.org")
        t("Index Exchange", ADS, "casalemedia.com")
        t("Moat (Oracle)", ADS, "moatads.com")
        t("DoubleVerify", ADS, "doubleverify.com")
        t("IAS", ADS, "adsafeprotected.com")
        t("Yandex Ads", ADS, "yandexadexchange.net", "an.yandex.ru")
        t("Huawei Ads", ADS, "ads.huawei.com", "adx-dra.op.hicloud.com")
        t("Xiaomi Ads", ADS, "ad.xiaomi.com", "ad.intl.xiaomi.com", "globalapi.ad.xiaomi.com")
        t("Samsung Ads", ADS, "samsungads.com", "ad.samsungadhub.com")
        t("Bigo Ads", ADS, "bigoad.com")
        t("Yahoo Ads", ADS, "ads.yahoo.com", "advertising.com")
        t("Tencent Ads (GDT)", ADS, "gdt.qq.com", "e.qq.com")
        // ---------------- بصمة
        t("FingerprintJS", FINGERPRINT, "fpjs.io", "fingerprint.com")
        t("ThreatMetrix", FINGERPRINT, "online-metrix.net")
        // ---------------- خدمات
        s("Apple", SERVICE, "apple.com", "icloud.com", "mzstatic.com", "apple-cloudkit.com")
        s("Microsoft", SERVICE, "microsoft.com", "live.com", "msn.com", "bing.com", "office.com", "office.net",
            "windows.net", "azure.com", "skype.com", "outlook.com", "msftconnecttest.com", "xboxlive.com")
        s("Amazon", SERVICE, "amazon.com", "amazonaws.com", "media-amazon.com", "ssl-images-amazon.com")
        s("Amazon CloudFront", CDN, "cloudfront.net")
        s("Cloudflare", CDN, "cloudflare.com", "cloudflare.net", "cloudflareinsights.com", "cdnjs.cloudflare.com", "workers.dev")
        s("Akamai", CDN, "akamai.net", "akamaized.net", "akamaihd.net", "akamaiedge.net", "edgekey.net", "edgesuite.net")
        s("Fastly", CDN, "fastly.net", "fastlylb.net", "fastly.com")
        s("jsDelivr", CDN, "jsdelivr.net")
        s("Netflix", SERVICE, "netflix.com", "nflxvideo.net", "nflximg.net", "nflxext.com", "nflxso.net")
        s("Spotify", SERVICE, "spotify.com", "scdn.co", "spotifycdn.com")
        s("Telegram", SOCIAL, "telegram.org", "t.me", "telegram.me", "telesco.pe", "tdesktop.com")
        s("Snapchat", SOCIAL, "snapchat.com", "sc-cdn.net", "snap-dev.net", "snapkit.com")
        s("X (Twitter)", SOCIAL, "twitter.com", "x.com", "twimg.com", "t.co")
        s("Discord", SOCIAL, "discord.com", "discord.gg", "discordapp.com", "discordapp.net")
        s("Reddit", SOCIAL, "reddit.com", "redd.it", "redditmedia.com", "redditstatic.com")
        s("LinkedIn", SOCIAL, "linkedin.com", "licdn.com")
        s("Pinterest", SOCIAL, "pinterest.com", "pinimg.com")
        s("Truecaller", SERVICE, "truecaller.com", "tcl.st")
        s("Samsung", SYSTEM, "samsung.com", "samsungcloud.com", "samsungapps.com", "samsungosp.com", "samsungdm.com", "samsungqbe.com")
        s("Xiaomi", SYSTEM, "xiaomi.com", "miui.com", "mi.com", "xiaomi.net")
        s("Huawei", SYSTEM, "huawei.com", "hicloud.com", "dbankcloud.com", "dbankcdn.com")
        s("Oppo / Realme", SYSTEM, "oppomobile.com", "heytapmobi.com", "heytap.com", "realme.com", "coloros.com")
        s("Vivo", SYSTEM, "vivo.com", "vivoglobal.com")
        s("GitHub", SERVICE, "github.com", "githubusercontent.com", "github.io")
        s("Zoom", SERVICE, "zoom.us")
        s("Wikipedia", SERVICE, "wikipedia.org", "wikimedia.org")
        s("Shein", SERVICE, "shein.com", "ltwebstatic.com")
        s("Temu", SERVICE, "temu.com", "kwcdn.com")
        s("Alibaba / AliExpress", SERVICE, "aliexpress.com", "alicdn.com", "alibaba.com", "aliyuncs.com")
        s("Tencent", SERVICE, "qq.com", "wechat.com", "weixin.qq.com", "tencent.com", "gtimg.com")
        s("Valve (Steam)", SERVICE, "steampowered.com", "steamcommunity.com", "steamstatic.com")
        s("PUBG / Krafton", SERVICE, "pubgmobile.com", "igamecj.com", "krafton.com")
        s("Supercell", SERVICE, "supercell.com", "supercell.net")
    }

    fun lookup(domain: String?): Company? {
        if (domain.isNullOrEmpty()) return null
        var cur = domain.lowercase().trimEnd('.')
        while (true) {
            map[cur]?.let { return it }
            val i = cur.indexOf('.')
            if (i < 0) return null
            cur = cur.substring(i + 1)
            if ('.' !in cur) return null
        }
    }
}
