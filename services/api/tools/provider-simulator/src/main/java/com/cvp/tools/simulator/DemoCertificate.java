package com.cvp.tools.simulator;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;

/** A throwaway key and self-signed certificate, made with openssl on each use so no key is committed. */
public record DemoCertificate(String keyPem, String certificatePem) {
    public static DemoCertificate create(int days) throws Exception {
        Path dir = Files.createTempDirectory("demo-cert");
        try {
            Process p = new ProcessBuilder("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", "key.pem", "-out", "cert.pem",
                    "-days", Integer.toString(days), "-subj", "/CN=Demo Bank (synthetic)").directory(dir.toFile())
                    .redirectErrorStream(true).redirectOutput(dir.resolve("log").toFile()).start();
            if (!p.waitFor(30, TimeUnit.SECONDS) || p.exitValue() != 0) throw new IllegalStateException("openssl failed");
            return new DemoCertificate(Files.readString(dir.resolve("key.pem")), Files.readString(dir.resolve("cert.pem")));
        } finally {
            try (var files = Files.walk(dir)) {
                for (Path f : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(f);
            }
        }
    }
}
