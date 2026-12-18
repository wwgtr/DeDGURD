-keep class com.dedgurd.app.vpn.** { *; }
-dontwarn org.jetbrains.annotations.**

# BouncyCastle: نستخدمه لبناء الشهادات فقط
-keep class org.bouncycastle.asn1.** { *; }
-keep class org.bouncycastle.cert.** { *; }
-keep class org.bouncycastle.operator.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**

# Shizuku: نستدعي newProcess بالانعكاس
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
