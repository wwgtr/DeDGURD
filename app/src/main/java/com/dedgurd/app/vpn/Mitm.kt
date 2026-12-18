package com.dedgurd.app.vpn

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.LruCache
import com.dedgurd.app.data.Crash
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils
import org.bouncycastle.operator.ContentSigner
import org.bouncycastle.operator.DefaultSignatureAlgorithmIdentifierFinder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * شهادة فحص HTTPS خاصة بهذا الجهاز فقط:
 *  - المفتاح الخاص يتولد داخل شريحة الأمان (Android Keystore) وما يطلع منها أبداً.
 *  - كل موقع ياخذ شهادة فرعية تتوقع بهذا المفتاح لحظياً.
 *  - الاتصال بالخادم الحقيقي يتحقق من شهادته بشكل كامل، فالفحص ما يضعف حمايتك.
 */
object Mitm {
    private const val ALIAS = "dedgurd_inspection_ca"
    private val PW = "dedgurd".toCharArray()
    @Volatile var ca: X509Certificate? = null; private set
    private lateinit var caFile: File
    private val leafKp: KeyPair by lazy {
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    }
    private val contexts = LruCache<String, SSLContext>(256)
    /** uid|host -> وقت: التطبيق رفض شهادتنا، فنخليه يمر بدون فحص. */
    private val pinned = ConcurrentHashMap<String, Long>()
    @Volatile var installedCache = false; private set

    fun init(ctx: Context) {
        caFile = File(ctx.filesDir, "inspection_ca.der")
        runCatching {
            if (caFile.exists() && keyEntry() != null) {
                ca = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(caFile.readBytes())) as X509Certificate
                refreshInstalled()
            }
        }.onFailure { Crash.error("mitm-init", it) }
    }

    private fun keyEntry(): PrivateKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null)
        ks.getKey(ALIAS, null) as? PrivateKey
    }.getOrNull()

    /** يولّد شهادة جديدة (أو يرجع الموجودة). */
    @Synchronized
    fun ensureCa(): X509Certificate {
        ca?.let { return it }
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        kpg.initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build())
        val kp = kpg.generateKeyPair()
        val now = System.currentTimeMillis()
        val name = X500Name("CN=DeDGURD Inspection CA,OU=This device only,O=DeDGURD")
        val b = X509v3CertificateBuilder(name, BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE),
            Date(now - 86400_000L), Date(now + 3650L * 86400_000L), name, SubjectPublicKeyInfo.getInstance(kp.public.encoded))
        val ext = JcaX509ExtensionUtils()
        b.addExtension(Extension.basicConstraints, true, BasicConstraints(0))
        b.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign))
        b.addExtension(Extension.subjectKeyIdentifier, false, ext.createSubjectKeyIdentifier(kp.public))
        val cert = toX509(b.build(KsSigner(kp.private)).encoded)
        caFile.writeBytes(cert.encoded)
        ca = cert
        contexts.evictAll()
        return cert
    }

    /** يحذف الشهادة والمفتاح نهائياً. */
    @Synchronized
    fun reset() {
        runCatching { val ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null); ks.deleteEntry(ALIAS) }
        caFile.delete(); ca = null; contexts.evictAll(); pinned.clear(); installedCache = false
    }

    private fun toX509(der: ByteArray) =
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate

    /** هل المستخدم نصّب شهادتنا كشهادة موثوقة؟ */
    fun refreshInstalled(): Boolean {
        val c = ca ?: run { installedCache = false; return false }
        installedCache = runCatching {
            val ks = KeyStore.getInstance("AndroidCAStore"); ks.load(null)
            ks.aliases().toList().filter { it.startsWith("user:") }.any { (ks.getCertificate(it) as? X509Certificate)?.encoded?.contentEquals(c.encoded) == true }
        }.getOrDefault(false)
        return installedCache
    }

    fun isOurs(cert: X509Certificate?) = cert != null && ca?.encoded?.contentEquals(cert.encoded) == true

    fun ready() = ca != null && installedCache

    /** يحفظ الشهادة بالتنزيلات حتى تنصبها من الإعدادات. */
    fun exportToDownloads(ctx: Context): String {
        val c = ensureCa()
        val pem = "-----BEGIN CERTIFICATE-----\n" + Base64.encodeToString(c.encoded, Base64.DEFAULT) + "-----END CERTIFICATE-----\n"
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "DeDGURD-CA.crt")
            put(MediaStore.Downloads.MIME_TYPE, "application/x-x509-ca-cert")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DeDGURD")
        }
        val r = ctx.contentResolver
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: throw IllegalStateException("insert failed")
        r.openOutputStream(uri)?.use { it.write(pem.toByteArray()) }
        return "Download/DeDGURD/DeDGURD-CA.crt"
    }

    fun fingerprint(): String = ca?.let {
        java.security.MessageDigest.getInstance("SHA-256").digest(it.encoded).joinToString(":") { b -> "%02X".format(b) }.take(47)
    } ?: ""

    fun isPinned(uid: Int, host: String): Boolean {
        val t = pinned["$uid|$host"] ?: return false
        if (System.currentTimeMillis() - t > 24 * 3600_000L) { pinned.remove("$uid|$host"); return false }
        return true
    }

    fun markPinned(uid: Int, host: String) { pinned["$uid|$host"] = System.currentTimeMillis() }

    /** سياق TLS للتطبيق: شهادة فرعية لهذا الموقع موقّعة بشهادتنا. */
    fun serverContext(host: String): SSLContext {
        contexts.get(host)?.let { return it }
        val caCert = ca ?: throw IllegalStateException("no CA")
        val key = keyEntry() ?: throw IllegalStateException("CA key missing")
        val now = System.currentTimeMillis()
        val issuer = X500Name.getInstance(caCert.subjectX500Principal.encoded)
        val safe = host.replace(Regex("[^A-Za-z0-9.\\-*]"), "")
        val b = X509v3CertificateBuilder(issuer, BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE),
            Date(now - 86400_000L), Date(now + 300L * 86400_000L), X500Name("CN=$safe"),
            SubjectPublicKeyInfo.getInstance(leafKp.public.encoded))
        val ext = JcaX509ExtensionUtils()
        val isIp = host.all { it.isDigit() || it == '.' } || host.contains(':')
        b.addExtension(Extension.subjectAlternativeName, false,
            GeneralNames(GeneralName(if (isIp) GeneralName.iPAddress else GeneralName.dNSName, host)))
        b.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
        b.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.digitalSignature))
        b.addExtension(Extension.extendedKeyUsage, false, ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth))
        b.addExtension(Extension.authorityKeyIdentifier, false, ext.createAuthorityKeyIdentifier(caCert))
        b.addExtension(Extension.subjectKeyIdentifier, false, ext.createSubjectKeyIdentifier(leafKp.public))
        val leaf = toX509(b.build(KsSigner(key)).encoded)
        val ks = KeyStore.getInstance("PKCS12"); ks.load(null, null)
        ks.setKeyEntry("leaf", leafKp.private, PW, arrayOf(leaf, caCert))
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()); kmf.init(ks, PW)
        val ctx = SSLContext.getInstance("TLS"); ctx.init(kmf.keyManagers, null, null)
        contexts.put(host, ctx)
        return ctx
    }

    /** موقّع يستخدم مفتاح شريحة الأمان بدون ما يطلعه. */
    private class KsSigner(private val key: PrivateKey) : ContentSigner {
        private val buf = ByteArrayOutputStream()
        override fun getAlgorithmIdentifier(): AlgorithmIdentifier = DefaultSignatureAlgorithmIdentifierFinder().find("SHA256withECDSA")
        override fun getOutputStream(): OutputStream = buf
        override fun getSignature(): ByteArray = Signature.getInstance("SHA256withECDSA").run {
            initSign(key); update(buf.toByteArray()); sign()
        }
    }
}
