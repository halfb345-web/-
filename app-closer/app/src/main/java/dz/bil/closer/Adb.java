package dz.bil.closer;

import android.content.Context;
import android.os.Build;
import android.sun.security.x509.AlgorithmId;
import android.sun.security.x509.CertificateAlgorithmId;
import android.sun.security.x509.CertificateIssuerName;
import android.sun.security.x509.CertificateSerialNumber;
import android.sun.security.x509.CertificateSubjectName;
import android.sun.security.x509.CertificateValidity;
import android.sun.security.x509.CertificateVersion;
import android.sun.security.x509.CertificateX509Key;
import android.sun.security.x509.X500Name;
import android.sun.security.x509.X509CertImpl;
import android.sun.security.x509.X509CertInfo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Date;
import java.util.concurrent.TimeUnit;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;

/** The app's own ADB client: it talks to this phone's Wireless debugging, no other app needed. */
final class Adb extends AbsAdbConnectionManager {
    private static Adb instance;
    private PrivateKey key;
    private Certificate cert;

    static synchronized Adb get(Context c) throws Exception {
        if (instance == null) instance = new Adb(c);
        return instance;
    }

    private Adb(Context c) throws Exception {
        setApi(Build.VERSION.SDK_INT);
        setTimeout(15, TimeUnit.SECONDS);
        File keyFile = new File(c.getFilesDir(), "adb.key"), certFile = new File(c.getFilesDir(), "adb.cert");
        if (keyFile.exists() && certFile.exists()) {
            key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(keyFile.toPath())));
            cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(Files.readAllBytes(certFile.toPath())));
            return;
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair pair = g.generateKeyPair();
        key = pair.getPrivate();
        X500Name name = new X500Name("CN=AppCloser");
        Date now = new Date();
        X509CertInfo info = new X509CertInfo();
        info.set("version", new CertificateVersion(2));
        info.set("serialNumber", new CertificateSerialNumber(1));
        info.set("algorithmID", new CertificateAlgorithmId(AlgorithmId.get("SHA512withRSA")));
        info.set("subject", new CertificateSubjectName(name));
        info.set("issuer", new CertificateIssuerName(name));
        info.set("key", new CertificateX509Key(pair.getPublic()));
        info.set("validity", new CertificateValidity(now, new Date(now.getTime() + TimeUnit.DAYS.toMillis(3650))));
        X509CertImpl x = new X509CertImpl(info);
        x.sign(key, "SHA512withRSA");
        cert = x;
        Files.write(keyFile.toPath(), key.getEncoded());
        Files.write(certFile.toPath(), cert.getEncoded());
    }

    /** Output of a shell command, or null if it failed. */
    String run(String cmd) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (AdbStream stream = openStream("shell:" + Shell.wrap(cmd)); InputStream in = stream.openInputStream()) {
            byte[] buf = new byte[4096];
            try {
                for (int n; (n = in.read(buf, 0, buf.length)) >= 0; ) out.write(buf, 0, n);
            } catch (IOException closed) {
                // the library reports the end of the command this way
            }
        }
        return Shell.result(out.toString("UTF-8"));
    }

    @Override protected PrivateKey getPrivateKey() { return key; }
    @Override protected Certificate getCertificate() { return cert; }
    @Override protected String getDeviceName() { return "AppCloser"; }
}
