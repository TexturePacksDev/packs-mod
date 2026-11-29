package gg.texturepacks.mod.ornithe.platform;

import gg.texturepacks.mod.core.util.Log;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * HTTPS trust store for Packs' own connections on 1.8.9 (works on both legacy Java 8u51 and modern
 * Java 17/21/25 runtimes such as OneClient). Merges the JVM's own roots with pinned Let's Encrypt,
 * GTS, and GlobalSign roots bundled in the jar.
 */
public final class OrnitheTls {
    static final Map<String, String> ROOTS = new LinkedHashMap<String, String>();

    static {
        ROOTS.put("isrgrootx1.pem", "96bcec06264976f37460779acf28c5a7cfe8a3c0aae11a8ffcee05c0bddf08c6");
        ROOTS.put("isrg-root-x2.pem", "69729b8e15a86efc177a57afb7171dfc64add28c2fca8cf1507e34453ccb1470");
        ROOTS.put("gtsr1.pem", "d947432abde7b7fa90fc2e6b59101b1280e0e1c7e4e40fa3c6887fff57a7f4cf");
        ROOTS.put("gtsr2.pem", "8d25cd97229dbf70356bda4eb3cc734031e24cf00fafcfd32dc76eb5841c7ea8");
        ROOTS.put("gtsr3.pem", "34d8a73ee208d9bcdb0d956520934b4e40e69482596e8b6f73c8426b010a6f48");
        ROOTS.put("gtsr4.pem", "349dfa4058c5e263123b398ae795573c4e1313c83fe68f93556cd5e8031b3c7d");
        ROOTS.put("gsr1.pem", "ebd41040e4bb3ec742c9e381d31ef2a41a48b6685c96e7cef3c1df6cd4331c99");
        ROOTS.put("gsr4.pem", "b085d70b964f191a73e4af0d54ae7a0e07aafdaf9b71dd0862138ab7325a24a2");
    }

    private static volatile SSLSocketFactory factory;
    private static volatile boolean built;

    private OrnitheTls() {
    }

    public static SSLSocketFactory socketFactory() {
        if (!built) {
            synchronized (OrnitheTls.class) {
                if (!built) {
                    try {
                        factory = context(true).getSocketFactory();
                    } catch (Exception e) {
                        Log.warn("Packs: could not add the bundled root certificates, using the Java defaults: " + e);
                        factory = null;
                    }
                    built = true;
                }
            }
        }
        return factory;
    }

    public static SSLContext context(boolean withJvmRoots) throws Exception {
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        int n = 0;
        if (withJvmRoots) {
            TrustManagerFactory defaults = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            defaults.init((KeyStore) null);
            for (TrustManager tm : defaults.getTrustManagers()) {
                if (!(tm instanceof X509TrustManager)) continue;
                for (X509Certificate c : ((X509TrustManager) tm).getAcceptedIssuers()) {
                    store.setCertificateEntry("jvm-" + (n++), c);
                }
            }
        }
        int bundled = 0;
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        for (Map.Entry<String, String> root : ROOTS.entrySet()) {
            InputStream in = OrnitheTls.class.getResourceAsStream("/packs-certs/" + root.getKey());
            if (in == null) {
                Log.warn("Packs: bundled root " + root.getKey() + " is missing");
                continue;
            }
            try {
                Collection<? extends Certificate> certs = cf.generateCertificates(in);
                for (Certificate c : certs) {
                    String sha = sha256(c.getEncoded());
                    if (!sha.equals(root.getValue())) {
                        Log.warn("Packs: bundled root " + root.getKey() + " has an unexpected fingerprint, ignored");
                        continue;
                    }
                    store.setCertificateEntry("packs-" + root.getKey(), c);
                    bundled++;
                }
            } finally {
                in.close();
            }
        }
        if (bundled == 0 && !withJvmRoots) throw new IllegalStateException("no bundled roots");
        TrustManagerFactory tmf = TrustManagerFactory.getInstance("PKIX");
        tmf.init(store);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, tmf.getTrustManagers(), null);
        Log.info("Packs TLS: " + n + " JVM roots + " + bundled + " bundled roots");
        return ctx;
    }

    static String sha256(byte[] data) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder(64);
        for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return sb.toString();
    }
}
