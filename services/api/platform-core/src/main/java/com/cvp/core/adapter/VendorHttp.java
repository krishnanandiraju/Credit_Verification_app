package com.cvp.core.adapter;

import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import javax.net.ssl.SSLHandshakeException;

/** One HTTP exchange with a vendor. Never logs and never puts vendor or exception text in messages. */
public final class VendorHttp {
    public static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private final HttpClient client;

    public VendorHttp() {
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1).build();
    }

    /** cls is RETRYABLE when the request cannot have reached the vendor, VENDOR_DOWN when it may have. */
    public static final class VendorUnreachable extends Exception {
        private final ErrorClass cls;

        VendorUnreachable(ErrorClass cls, String message) {
            super(message);
            this.cls = cls;
        }

        public ErrorClass cls() {
            return cls;
        }
    }

    public HttpResponse<byte[]> send(HttpRequest request) throws VendorUnreachable {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (ConnectException | HttpConnectTimeoutException | UnknownHostException e) {
            throw new VendorUnreachable(ErrorClass.RETRYABLE, "cannot connect to the provider; check network access and IP whitelisting");
        } catch (SSLHandshakeException e) {
            throw new VendorUnreachable(ErrorClass.RETRYABLE, "secure connection to the provider failed; check its certificate");
        } catch (IOException e) {
            throw new VendorUnreachable(ErrorClass.VENDOR_DOWN, "the provider did not answer in time");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VendorUnreachable(ErrorClass.VENDOR_DOWN, "the call to the provider was interrupted");
        }
    }
}
