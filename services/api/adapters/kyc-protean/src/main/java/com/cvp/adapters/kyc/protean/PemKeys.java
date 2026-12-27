package com.cvp.adapters.kyc.protean;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/** Reads the signing key (unencrypted PKCS#8 PEM) and certificate (X.509 PEM) the bank uploaded. */
final class PemKeys {
    private PemKeys() {}

    static PrivateKey privateKey(char[] pem) throws GeneralSecurityException {
        String s = new String(pem);
        if (!s.contains("-----BEGIN PRIVATE KEY-----")) throw new GeneralSecurityException("not PKCS#8 PEM");
        byte[] der = decode(s, "PRIVATE KEY");
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } finally {
            Arrays.fill(der, (byte) 0);
        }
    }

    static X509Certificate certificate(char[] pem) throws GeneralSecurityException {
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(new String(pem).getBytes(StandardCharsets.US_ASCII)));
    }

    static boolean matches(PrivateKey key, X509Certificate cert) {
        return key instanceof RSAPrivateCrtKey k && cert.getPublicKey() instanceof RSAPublicKey p
                && k.getModulus().equals(p.getModulus()) && k.getPublicExponent().equals(p.getPublicExponent());
    }

    private static byte[] decode(String pem, String type) throws GeneralSecurityException {
        String body = pem.replace("-----BEGIN " + type + "-----", "").replace("-----END " + type + "-----", "").replaceAll("\\s", "");
        try {
            return Base64.getDecoder().decode(body);
        } catch (IllegalArgumentException e) {
            throw new GeneralSecurityException("bad PEM body");
        }
    }
}
