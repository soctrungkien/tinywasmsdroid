package id.tinydroid.suite;

import android.security.KeyPairGeneratorSpec;
import android.security.keystore.*;
import java.math.BigInteger;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** The keystore, used the ways apps use it. */
class Keys {
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    static final byte[] M = "a secret message that is long enough for several blocks".getBytes();
    static KeyStore store() throws Exception { KeyStore k = KeyStore.getInstance("AndroidKeyStore"); k.load(null); return k; }

    static final char[] WORD = "changeit".toCharArray();
    /** A key store as an app brings one along. The server has made it. */
    static KeyStore bag(String kind, String name, char[] word) throws Exception { KeyStore k = KeyStore.getInstance(kind); k.load(new java.io.ByteArrayInputStream(Suite.get("http://10.0.2.2:" + Suite.prop("debug.port") + "/" + name, null)), word); return k; }
    static javax.net.ssl.TrustManager[] trust(KeyStore k) throws Exception { javax.net.ssl.TrustManagerFactory t = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm()); t.init(k); return t.getTrustManagers(); }
    static javax.net.ssl.KeyManager[] shown(KeyStore k, char[] word) throws Exception { javax.net.ssl.KeyManagerFactory f = javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm()); f.init(k, word); return f.getKeyManagers(); }
    /** Who the server says has come, and with which version of TLS */
    static String who(String port, String version, KeyStore own, char[] word, KeyStore trust) throws Exception {
        javax.net.ssl.SSLContext x = javax.net.ssl.SSLContext.getInstance(version); x.init(own == null ? null : shown(own, word), trust(trust), null); return new String(Suite.get("https://10.0.2.2:" + Suite.prop(port) + "/who", x.getSocketFactory()));
    }

    static void all(Suite s) {
        if (!Suite.prop("debug.mutual").isEmpty()) s.test("a server that asks who comes", () -> {
            KeyStore ca = KeyStore.getInstance(KeyStore.getDefaultType()); ca.load(null, null); ca.setCertificateEntry("ca", Suite.cert(Suite.get("http://10.0.2.2:" + Suite.prop("debug.port") + "/ca.pem", null)));
            KeyStore rsa = bag("PKCS12", "rsa.p12", WORD), ec = bag("PKCS12", "ec.p12", WORD), both = bag("BKS", "client.bks", WORD), phone = store(); List<String> names = Collections.list(both.aliases()); Collections.sort(names); eq(names, Arrays.asList("ec", "old", "rsa"));
            for (String a : Collections.list(phone.aliases())) phone.deleteEntry(a);
            for (String v : new String[] { "TLSv1.2", "TLSv1.3" }) {
                try { who("debug.mutual", v, null, null, ca); eq(1, 2); } catch (java.io.IOException e) { }
                eq(who("debug.mutual", v, rsa, WORD, ca), "client with rsa " + v); eq(who("debug.mutual", v, ec, WORD, ca), "client with ec " + v);
                for (String n : new String[] { "rsa", "ec" }) {
                    // out of the store of an app into one in memory, and into the one of the phone, which does not give the key away again
                    KeyStore one = KeyStore.getInstance("BKS"); one.load(null, null); one.setKeyEntry(n, both.getKey(n, WORD), WORD, both.getCertificateChain(n)); eq(who("debug.mutual", v, one, WORD, ca), "client with " + n + " " + v);
                    phone.setKeyEntry(n, both.getKey(n, WORD), null, both.getCertificateChain(n)); eq(who("debug.mutual", v, phone, null, ca), "client with " + n + " " + v); phone.deleteEntry(n);
                }
                // a server whose certificate has expired and is signed by itself: nobody goes there but an app that brings along just this one as what it trusts
                try { who("debug.expired", v, both, WORD, ca); eq(1, 2); } catch (javax.net.ssl.SSLHandshakeException e) { } String w = who("debug.expired", v, both, WORD, both); eq(w.startsWith("client with ") && w.endsWith(v), true);
            }
            javax.net.ssl.X509KeyManager m = (javax.net.ssl.X509KeyManager) shown(both, WORD)[0]; Principal by = ((java.security.cert.X509Certificate) both.getCertificateChain("ec")[1]).getSubjectX500Principal(), other = ((java.security.cert.X509Certificate) ca.getCertificate("ca")).getSubjectX500Principal();
            for (String n : new String[] { "rsa", "ec" }) { eq(m.chooseClientAlias(new String[] { n.toUpperCase() }, new Principal[] { other, by }, null), n); eq(m.chooseClientAlias(new String[] { n.toUpperCase() }, new Principal[] { other }, null), null); }
            try { bag("BKS", "client.bks", "wrong".toCharArray()); eq(1, 2); } catch (java.io.IOException e) { }
        });
        s.test("keystore: secret keys", () -> {
            List<String> names = new ArrayList<>(); for (Provider p : Security.getProviders()) names.add(p.getName());
            eq(names, Arrays.asList("AndroidNSSP", "AndroidOpenSSL", "CertPathProvider", "AndroidKeyStoreBCWorkaround", "BC", "HarmonyJSSE", "AndroidKeyStore"));
            KeyStore k = store();
            for (String a : Collections.list(k.aliases())) k.deleteEntry(a);
            eq(k.size(), 0); eq(k.containsAlias("aes"), false);
            KeyGenerator g = KeyGenerator.getInstance("AES", "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder("aes", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build());
            SecretKey a = g.generateKey(); eq(a.getEncoded(), null);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, a); byte[] iv = c.getIV(); eq(iv.length, 12); c.updateAAD("header".getBytes()); byte[] x = c.doFinal(M); eq(x.length, M.length + 16);
            // as after a restart: from the store and not the object that was made
            SecretKey b = (SecretKey) store().getKey("aes", null);
            c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, b, new GCMParameterSpec(128, iv)); c.updateAAD("header".getBytes()); eq(new String(c.doFinal(x)), new String(M));
            x[3] ^= 1; c.init(Cipher.DECRYPT_MODE, b, new GCMParameterSpec(128, iv)); c.updateAAD("header".getBytes()); try { c.doFinal(x); eq(1, 2); } catch (AEADBadTagException e) { }
            try { c.init(Cipher.ENCRYPT_MODE, b, new GCMParameterSpec(128, iv)); eq(1, 2); } catch (InvalidAlgorithmParameterException e) { }
            try { Cipher.getInstance("AES/CBC/PKCS7Padding").init(Cipher.ENCRYPT_MODE, b); eq(1, 2); } catch (InvalidKeyException e) { }
            KeyInfo i = (KeyInfo) SecretKeyFactory.getInstance("AES", "AndroidKeyStore").getKeySpec(b, KeyInfo.class);
            eq(i.getKeySize(), 256); eq(i.isInsideSecureHardware(), false); eq(i.getOrigin(), KeyProperties.ORIGIN_GENERATED); eq(Arrays.toString(i.getBlockModes()), "[GCM]"); eq(i.isUserAuthenticationRequired(), false);
            g.init(new KeyGenParameterSpec.Builder("cbc", 3).setBlockModes("CBC", "CTR", "ECB").setEncryptionPaddings("PKCS7Padding", "NoPadding").setRandomizedEncryptionRequired(false).build()); a = g.generateKey();
            for (String t : new String[] { "AES/CBC/PKCS7Padding", "AES/CTR/NoPadding", "AES/ECB/PKCS7Padding" }) { c = Cipher.getInstance(t); c.init(1, a); iv = c.getIV(); x = c.doFinal(M); if (iv == null) c.init(2, a); else c.init(2, a, new IvParameterSpec(iv)); eq(new String(c.doFinal(x)), new String(M)); }
            // larger than what goes to the keystore at once
            byte[] big = new byte[200_000]; new Random(5).nextBytes(big); c = Cipher.getInstance("AES/CBC/PKCS7Padding"); c.init(1, a, new IvParameterSpec(new byte[16])); x = c.doFinal(big); c.init(2, a, new IvParameterSpec(new byte[16])); eq(Arrays.equals(c.doFinal(x), big), true);
            // a key somebody brings has to give what it gives elsewhere
            SecretKey own = new SecretKeySpec("0123456789abcdef".getBytes(), "AES"); k.setEntry("own", new KeyStore.SecretKeyEntry(own), new KeyProtection.Builder(3).setBlockModes("CBC").setEncryptionPaddings("PKCS7Padding").setRandomizedEncryptionRequired(false).build());
            c.init(1, k.getKey("own", null), new IvParameterSpec(new byte[16])); x = c.doFinal(M); Cipher d = Cipher.getInstance("AES/CBC/PKCS5Padding"); d.init(1, own, new IvParameterSpec(new byte[16])); eq(Suite.hex(x), Suite.hex(d.doFinal(M)));
            g = KeyGenerator.getInstance("HmacSHA256", "AndroidKeyStore"); g.init(new KeyGenParameterSpec.Builder("mac", KeyProperties.PURPOSE_SIGN).build()); g.generateKey();
            Mac m = Mac.getInstance("HmacSHA256"); m.init(k.getKey("mac", null)); x = m.doFinal(M); eq(x.length, 32); m.init(store().getKey("mac", null)); m.update(M, 0, 10); m.update(M, 10, M.length - 10); eq(Suite.hex(m.doFinal()), Suite.hex(x));
            List<String> l = Collections.list(k.aliases()); Collections.sort(l); eq(l, Arrays.asList("aes", "cbc", "mac", "own")); eq(k.isKeyEntry("aes"), true); eq(k.isCertificateEntry("aes"), false); eq(k.getCreationDate("aes") != null, true); eq(k.getEntry("aes", null) instanceof KeyStore.SecretKeyEntry, true);
            k.deleteEntry("aes"); eq(k.containsAlias("aes"), false); eq(k.getKey("aes", null), null);
            try { c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(1, b); eq(1, 2); } catch (InvalidKeyException e) { }
            try { g = KeyGenerator.getInstance("AES", "AndroidKeyStore"); g.init(new KeyGenParameterSpec.Builder("auth", 3).setBlockModes("GCM").setEncryptionPaddings("NoPadding").setUserAuthenticationRequired(true).build()); eq(1, 2); } catch (InvalidAlgorithmParameterException e) { }
            for (String n : new String[] { "cbc", "mac", "own" }) k.deleteEntry(n);
        });
        s.test("keystore: key pairs", () -> {
            KeyStore k = store();
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC", "AndroidKeyStore");
            g.initialize(new KeyGenParameterSpec.Builder("ec", KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY).setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1")).setDigests("SHA-256", "NONE").build());
            KeyPair p = g.generateKeyPair(); eq(p.getPrivate().getEncoded(), null); eq(((ECKey) p.getPrivate()).getParams().getCurve().getField().getFieldSize(), 256);
            PrivateKey q = (PrivateKey) store().getKey("ec", null); PublicKey o = store().getCertificate("ec").getPublicKey(); eq(o, p.getPublic());
            Signature s1 = Signature.getInstance("SHA256withECDSA"); s1.initSign(q); s1.update(M); byte[] x = s1.sign();
            PublicKey plain = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(o.getEncoded()));
            for (PublicKey v : new PublicKey[] { plain, p.getPublic() }) { s1 = Signature.getInstance("SHA256withECDSA"); s1.initVerify(v); s1.update(M); eq(s1.verify(x), true); s1.initVerify(v); s1.update(M, 1, 5); eq(s1.verify(x), false); }
            try { s1 = Signature.getInstance("SHA512withECDSA"); s1.initSign(q); s1.update(M); s1.sign(); eq(1, 2); } catch (InvalidKeyException e) { }
            store().getCertificate("ec").verify(o); eq(((java.security.cert.X509Certificate) k.getCertificate("ec")).getSubjectDN().getName(), "CN=fake");
            try { g.initialize(new KeyGenParameterSpec.Builder("att", KeyProperties.PURPOSE_SIGN).setDigests("SHA-256").setAttestationChallenge(new byte[16]).build()); g.generateKeyPair(); eq(1, 2); } catch (ProviderException e) { } eq(k.containsAlias("att"), false);
            // brought from outside, with a certificate
            KeyStore.PrivateKeyEntry e0 = (KeyStore.PrivateKeyEntry) k.getEntry("ec", null); KeyPairGenerator h = KeyPairGenerator.getInstance("EC"); h.initialize(new ECGenParameterSpec("secp256r1")); KeyPair own = h.generateKeyPair();
            try { k.setEntry("own", new KeyStore.PrivateKeyEntry(e0.getPrivateKey(), new java.security.cert.Certificate[] { e0.getCertificate() }), new KeyProtection.Builder(KeyProperties.PURPOSE_SIGN).build()); } catch (KeyStoreException e) { }
            g = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore");
            g.initialize(new KeyGenParameterSpec.Builder("rsa", 15).setKeySize(1024).setDigests("SHA-256", "SHA-1").setSignaturePaddings("PKCS1", "PSS").setEncryptionPaddings("PKCS1Padding", "OAEPPadding").setCertificateSubject(new javax.security.auth.x500.X500Principal("CN=test")).setCertificateSerialNumber(BigInteger.TEN).build());
            p = g.generateKeyPair(); eq(((RSAPublicKey) p.getPublic()).getModulus().bitLength(), 1024);
            plain = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(p.getPublic().getEncoded()));
            for (String t : new String[] { "SHA256withRSA", "SHA256withRSA/PSS" }) { s1 = Signature.getInstance(t); s1.initSign(p.getPrivate()); s1.update(M); x = s1.sign(); s1 = Signature.getInstance(t); s1.initVerify(plain); s1.update(M); eq(s1.verify(x), true); }
            for (String t : new String[] { "RSA/ECB/PKCS1Padding", "RSA/ECB/OAEPWithSHA-256AndMGF1Padding" }) {
                Cipher c = Cipher.getInstance(t); AlgorithmParameterSpec a = t.contains("OAEP") ? new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT) : null;
                c.init(Cipher.ENCRYPT_MODE, plain, a); x = c.doFinal("session key".getBytes()); c = Cipher.getInstance(t); c.init(Cipher.DECRYPT_MODE, k.getKey("rsa", null), a); eq(new String(c.doFinal(x)), "session key");
            }
            Cipher w = Cipher.getInstance("RSA/ECB/PKCS1Padding"); w.init(Cipher.WRAP_MODE, plain); SecretKey sk = new SecretKeySpec(new byte[16], "AES"); x = w.wrap(sk); w = Cipher.getInstance("RSA/ECB/PKCS1Padding"); w.init(Cipher.UNWRAP_MODE, k.getKey("rsa", null)); eq(Suite.hex(w.unwrap(x, "AES", Cipher.SECRET_KEY).getEncoded()), Suite.hex(sk.getEncoded()));
            eq(((java.security.cert.X509Certificate) k.getCertificate("rsa")).getSubjectDN().getName(), "CN=test"); eq(((java.security.cert.X509Certificate) k.getCertificate("rsa")).getSerialNumber(), BigInteger.TEN); eq(k.getCertificateChain("rsa").length, 1); eq(k.getCertificateAlias(k.getCertificate("rsa")), "rsa");
            // the way before Android 6
            Calendar end = Calendar.getInstance(); end.add(Calendar.YEAR, 1);
            g.initialize(new KeyPairGeneratorSpec.Builder(s).setAlias("old").setSubject(new javax.security.auth.x500.X500Principal("CN=old")).setSerialNumber(BigInteger.ONE).setStartDate(new Date()).setEndDate(end.getTime()).setKeySize(1024).build()); p = g.generateKeyPair(); s1 = Signature.getInstance("SHA1withRSA"); s1.initSign(p.getPrivate()); s1.update(M); x = s1.sign(); s1.initVerify(p.getPublic()); s1.update(M); eq(s1.verify(x), true);
            for (String a : Collections.list(k.aliases())) k.deleteEntry(a); eq(k.size(), 0);
        });
    }
}
