package com.cvp.tools.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * SYNTHETIC Protean and Setu servers that follow our reading of their public documents. Passing here
 * shows our side is consistent; it does not prove the real provider accepts it.
 *
 * <p>Protean login: user {@code DEMOBANK} with the registered certificate. PAN ending {@code 0000F} not
 * found, {@code 5555F} inoperative, {@code 6666F} name mismatch, {@code 7777F} marked as death.
 * Setu login: {@code demo-client} / {@code demo-secret}, product {@code demo-product}. A mobile ending
 * {@code 0001} rejects the consent; the applicant approves others on the consent page.
 */
public final class ProviderSimulator implements AutoCloseable {
    private static final String TOKEN = "simulator-token";
    private final ObjectMapper json = new ObjectMapper();
    private final HttpServer server;
    private final String publicUrl;
    private volatile PublicKey registeredKey;
    private final Set<String> transactions = ConcurrentHashMap.newKeySet();
    private final Map<String, String> consents = new ConcurrentHashMap<>();
    private final Map<String, String[]> sessions = new ConcurrentHashMap<>();

    /** publicUrl: address browsers use for the consent page; null = this server's own address. */
    public ProviderSimulator(int port, String publicUrl) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/TIN/PanInquiryAPIBackEnd", ex -> handle(ex, this::protean));
        server.createContext("/setu/login", ex -> handle(ex, this::login));
        server.createContext("/v2/consents", ex -> handle(ex, this::consents));
        server.createContext("/v2/sessions", ex -> handle(ex, this::sessions));
        server.start();
        this.publicUrl = publicUrl != null ? publicUrl : url();
    }

    public static void main(String[] args) throws Exception {
        ProviderSimulator s = new ProviderSimulator(Integer.parseInt(System.getenv().getOrDefault("PORT", "9090")), System.getenv("PUBLIC_URL"));
        String cert = System.getenv("PROTEAN_CERT_FILE");
        if (cert != null) s.registerProteanCertificate(Files.readString(Path.of(cert)));
        System.out.println("provider simulator (synthetic) on " + s.url());
        Thread.currentThread().join();
    }

    public String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    public void registerProteanCertificate(String pem) throws Exception {
        registeredKey = CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII))).getPublicKey();
    }

    /** Stands in for the applicant's answer: ACTIVE, REJECTED, REVOKED or EXPIRED. */
    public void setConsent(String id, String status) {
        consents.put(id, status);
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private interface Handler {
        void run(HttpExchange ex) throws Exception;
    }

    private void handle(HttpExchange ex, Handler h) throws IOException {
        try (ex) {
            h.run(ex);
        } catch (Exception e) {
            send(ex, 500, json.createObjectNode().put("errorCode", "SimulatorError"));
        }
    }

    // --- Protean -----------------------------------------------------------------------------------

    private void protean(HttpExchange ex) throws Exception {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        ObjectNode out = json.createObjectNode();
        out.put("response_Code", proteanCode(ex, body));
        var data = out.putArray("outputData");
        if ("1".equals(out.path("response_Code").asText())) {
            for (JsonNode in : json.readTree(body).path("inputData")) data.add(panRecord(in));
        }
        send(ex, 200, out);
    }

    private String proteanCode(HttpExchange ex, String body) throws Exception {
        if (!"POST".equals(ex.getRequestMethod())) return "10";
        String user = header(ex, "User_ID");
        if (user.isEmpty() || user.length() > 12) return "15";
        if (!"DEMOBANK".equals(user)) return "3";
        if (!"4".equals(header(ex, "Version"))) return "12";
        String txn = header(ex, "Transaction_ID");
        if (txn.isEmpty() || txn.length() > 50 || !txn.matches("[A-Za-z0-9:_]+")) return "31";
        if (!transactions.add(txn)) return "24";
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Kolkata"));
        LocalDateTime sent = LocalDateTime.parse(header(ex, "Request_time"));
        if (sent.isAfter(now.plusSeconds(5)) || sent.isBefore(now.minusMinutes(30))) return "33";
        JsonNode root = json.readTree(body);
        String signature = root.path("signature").asText();
        if (signature.isEmpty()) return "19";
        if (registeredKey == null) return "18";
        String marker = "{\"inputData\":";
        String signed = body.substring(marker.length(), body.lastIndexOf(",\"signature\""));
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initVerify(registeredKey);
        s.update(signed.getBytes(StandardCharsets.UTF_8));
        if (!s.verify(Base64.getDecoder().decode(signature))) return "18";
        int n = root.path("inputData").size();
        if (n < 1 || n > 5) return "5";
        if (!Integer.toString(n).equals(header(ex, "Records_count"))) return "26";
        for (JsonNode in : root.path("inputData")) {
            if (!in.path("dob").asText().matches("\\d{2}/\\d{2}/\\d{4}")) return "29";
            if (in.path("name").asText().isBlank()) return "27";
        }
        return "1";
    }

    private ObjectNode panRecord(JsonNode in) {
        String pan = in.path("pan").asText();
        boolean missing = pan.endsWith("0000F");
        return json.createObjectNode().put("pan", pan)
                .put("pan_status", missing ? "N" : pan.endsWith("7777F") ? "ED" : "E")
                .put("name", missing ? "" : pan.endsWith("6666F") ? "N" : "Y").put("fathername", "")
                .put("dob", missing ? "" : "Y")
                .put("seeding_status", missing ? "" : pan.endsWith("5555F") ? "R" : "Y");
    }

    // --- Setu --------------------------------------------------------------------------------------

    private void login(HttpExchange ex) throws Exception {
        JsonNode in = json.readTree(ex.getRequestBody().readAllBytes());
        if ("demo-client".equals(in.path("clientID").asText()) && "demo-secret".equals(in.path("secret").asText())) {
            send(ex, 200, json.createObjectNode().put("access_token", TOKEN));
        } else {
            send(ex, 400, json.createObjectNode().put("success", false));
        }
    }

    private boolean refused(HttpExchange ex) throws IOException {
        if (("Bearer " + TOKEN).equals(header(ex, "Authorization")) && "demo-product".equals(header(ex, "x-product-instance-id"))) return false;
        send(ex, 403, json.createObjectNode().put("errorCode", "Forbidden"));
        return true;
    }

    private void consents(HttpExchange ex) throws Exception {
        String rest = ex.getRequestURI().getPath().substring("/v2/consents".length());
        if (rest.startsWith("/webview/")) {
            webview(ex, rest.substring("/webview/".length()));
            return;
        }
        if (refused(ex)) return;
        if ("POST".equals(ex.getRequestMethod()) && rest.isEmpty()) {
            JsonNode in = json.readTree(ex.getRequestBody().readAllBytes());
            for (String f : new String[] {"consentDuration", "consentMode", "fetchType", "consentTypes", "fiTypes", "vua", "purpose", "dataRange", "dataLife", "frequency"}) {
                if (!in.hasNonNull(f)) {
                    send(ex, 400, json.createObjectNode().put("errorCode", "InvalidRequest"));
                    return;
                }
            }
            String id = UUID.randomUUID().toString();
            consents.put(id, in.path("vua").asText().split("@")[0].endsWith("0001") ? "REJECTED" : "PENDING");
            send(ex, 201, json.createObjectNode().put("id", id).put("url", publicUrl + "/v2/consents/webview/" + id).put("status", "PENDING"));
            return;
        }
        String id = rest.replaceFirst("^/", "");
        String status = consents.get(id);
        if (status == null) send(ex, 404, json.createObjectNode().put("errorCode", "NotFound"));
        else send(ex, 200, json.createObjectNode().put("id", id).put("status", status));
    }

    private void webview(HttpExchange ex, String id) throws IOException {
        if (!consents.containsKey(id)) {
            send(ex, 404, json.createObjectNode().put("errorCode", "NotFound"));
            return;
        }
        String message = "Share 12 months of bank statements with the bank? <form method='post'><button>Approve</button></form>";
        if ("POST".equals(ex.getRequestMethod())) {
            consents.put(id, "ACTIVE");
            message = "Approved. You can close this page.";
        }
        byte[] b = ("<!doctype html><meta charset='utf-8'><title>Simulated consent</title><body style='font:18px sans-serif;margin:3rem'>"
                + "<h1>Simulated consent page</h1><p>Synthetic data only.</p><p>" + message + "</p>").getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
    }

    private void sessions(HttpExchange ex) throws Exception {
        if (refused(ex)) return;
        String rest = ex.getRequestURI().getPath().substring("/v2/sessions".length()).replaceFirst("^/", "");
        if ("POST".equals(ex.getRequestMethod())) {
            String consent = json.readTree(ex.getRequestBody().readAllBytes()).path("consentId").asText();
            if (!"ACTIVE".equals(consents.get(consent))) {
                send(ex, 400, json.createObjectNode().put("errorCode", "InvalidConsentStatus"));
                return;
            }
            String id = UUID.randomUUID().toString();
            sessions.put(id, new String[] {consent});
            send(ex, 201, json.createObjectNode().put("id", id).put("status", "PENDING").put("consentId", consent));
            return;
        }
        String[] s = sessions.get(rest);
        if (s == null) {
            send(ex, 404, json.createObjectNode().put("errorCode", "NotFound"));
            return;
        }
        ObjectNode out = json.createObjectNode().put("id", rest).put("status", "COMPLETED").put("format", "json").put("consentId", s[0]);
        ObjectNode acc = out.putArray("fips").addObject().put("fipID", "SIMULATED-FIP").putArray("accounts").addObject()
                .put("maskedAccNumber", "XXXXXXXX4321").put("status", "DELIVERED");
        ObjectNode account = acc.putObject("data").putObject("account").put("type", "deposit").put("maskedAccNumber", "XXXXXXXX4321");
        var txns = account.putObject("transactions").putArray("transaction");
        Instant now = Instant.now();
        for (int m = 0; m < 12; m++) {
            txn(txns.addObject(), "CREDIT", "55000", "SALARY SIMULATED EMPLOYER", now, m);
            txn(txns.addObject(), "DEBIT", "12500", "NACH-HOME LOAN EMI", now, m);
        }
        txn(txns.addObject(), "DEBIT", "590", "CHQ RTN CHARGES", now, 2);
        send(ex, 200, out);
    }

    private static void txn(ObjectNode n, String type, String amount, String narration, Instant now, int monthsAgo) {
        n.put("type", type).put("amount", amount).put("narration", narration)
                .put("valueDate", now.minusSeconds(monthsAgo * 30L * 86400).toString().substring(0, 10));
    }

    private static String header(HttpExchange ex, String name) {
        String v = ex.getRequestHeaders().getFirst(name);
        return v == null ? "" : v;
    }

    private void send(HttpExchange ex, int status, ObjectNode body) throws IOException {
        byte[] b = json.writeValueAsBytes(body);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, b.length);
        ex.getResponseBody().write(b);
    }
}
