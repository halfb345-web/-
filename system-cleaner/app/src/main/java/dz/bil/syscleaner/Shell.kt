package dz.bil.syscleaner

import android.content.Context
import android.os.Build
import android.sun.security.x509.*
import android.util.Base64
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.android.AndroidUtils
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.*
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.Random
import java.util.concurrent.TimeUnit

enum class Access { ROOT, ADB, NONE }

data class ShellResult(val code: Int, val out: String)

/** All calls block: use from a background thread. */
object Shell {
    @Volatile var access = Access.NONE
        private set
    private var manager: AdbManager? = null

    @Synchronized fun adb(ctx: Context) = manager ?: AdbManager(ctx.applicationContext).also { manager = it }

    fun connect(ctx: Context): Access {
        access = when {
            hasRoot() -> Access.ROOT
            connectAdb(ctx) -> Access.ADB
            else -> Access.NONE
        }
        return access
    }

    private fun hasRoot() = runCatching { su("id").out.contains("uid=0") }.getOrDefault(false)

    private fun su(cmd: String): ShellResult {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        if (!p.waitFor(20, TimeUnit.SECONDS)) { p.destroy(); return ShellResult(-1, "timeout") }
        return ShellResult(p.exitValue(), p.inputStream.bufferedReader().readText().trim())
    }

    private fun connectAdb(ctx: Context): Boolean {
        val m = runCatching { adb(ctx) }.getOrNull() ?: return false
        if (m.isConnected) return true
        // Android 11+: wireless debugging found by mDNS.
        if (Build.VERSION.SDK_INT >= 30 && runCatching { m.autoConnect(ctx, 6000) }.getOrDefault(false)) return true
        // Fallback: "adb tcpip 5555" (Android 8-10).
        return runCatching { m.connect(AndroidUtils.getHostIpAddress(ctx), 5555) }.getOrDefault(false)
    }

    fun run(ctx: Context, cmd: String): ShellResult = try {
        when (access) {
            Access.ROOT -> su(cmd)
            Access.ADB -> overAdb(ctx, cmd)
            Access.NONE -> ShellResult(-1, ctx.getString(R.string.need_access))
        }
    } catch (e: Exception) {
        access = Access.NONE
        ShellResult(-1, e.message ?: e.javaClass.simpleName)
    }

    private fun overAdb(ctx: Context, cmd: String): ShellResult {
        val marker = "__rc:"
        val buf = ByteArrayOutputStream()
        adb(ctx).openStream("shell:$cmd 2>&1; echo $marker\$?").use { stream ->
            val input = stream.openInputStream()
            val chunk = ByteArray(4096)
            try {
                while (!buf.toString().contains(Regex("$marker\\d+\\s"))) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                }
            } catch (e: IOException) {
                if (buf.size() == 0) throw e // otherwise the stream just closed after the output
            }
        }
        val text = buf.toString()
        val code = text.substringAfterLast(marker, "").trim().toIntOrNull() ?: -1
        return ShellResult(code, text.substringBeforeLast(marker).trim())
    }
}

/** Keeps the app's ADB identity (RSA key + self-signed certificate) in private storage. */
class AdbManager(ctx: Context) : AbsAdbConnectionManager() {
    private val key: PrivateKey
    private val cert: Certificate

    init {
        api = Build.VERSION.SDK_INT
        val keyFile = File(ctx.filesDir, "adb.key")
        val certFile = File(ctx.filesDir, "adb.crt")
        if (keyFile.exists() && certFile.exists()) {
            key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(Base64.decode(certFile.readText(), Base64.DEFAULT)))
        } else {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            key = pair.private
            cert = selfSigned(pair)
            keyFile.writeBytes(key.encoded)
            certFile.writeText(Base64.encodeToString(cert.encoded, Base64.DEFAULT))
        }
    }

    private fun selfSigned(pair: java.security.KeyPair): Certificate {
        val algorithm = "SHA512withRSA"
        val name = X500Name("CN=System Deep Cleaner Pro")
        val from = Date()
        val to = Date(from.time + 10L * 365 * 24 * 3600 * 1000)
        val info = X509CertInfo()
        info.set("version", CertificateVersion(2))
        info.set("serialNumber", CertificateSerialNumber(Random().nextInt() and Int.MAX_VALUE))
        info.set("algorithmID", CertificateAlgorithmId(AlgorithmId.get(algorithm)))
        info.set("subject", CertificateSubjectName(name))
        info.set("key", CertificateX509Key(pair.public))
        info.set("validity", CertificateValidity(from, to))
        info.set("issuer", CertificateIssuerName(name))
        return X509CertImpl(info).apply { sign(pair.private, algorithm) }
    }

    override fun getPrivateKey() = key
    override fun getCertificate() = cert
    override fun getDeviceName() = "SystemCleanerPro"
}
