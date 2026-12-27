package com.cvp.adapters.kyc.protean;

import com.cvp.core.adapter.AdapterResult;
import com.cvp.core.adapter.ConnectionTestResult;
import com.cvp.core.adapter.CredentialField;
import com.cvp.core.adapter.CredentialSchema;
import com.cvp.core.adapter.ErrorClass;
import com.cvp.core.adapter.IdempotencyKey;
import com.cvp.core.adapter.ProviderEndpoint;
import com.cvp.core.adapter.ProviderId;
import com.cvp.core.adapter.RawPayload;
import com.cvp.core.adapter.ResolvedCredentials;
import com.cvp.core.adapter.VendorHttp;
import com.cvp.core.adapter.VendorRef;
import com.cvp.core.port.KycProvider;
import com.cvp.core.port.KycRequest;
import com.cvp.core.port.KycResult;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Online PAN Verification, built from Protean's public "PAN Verification API Integration document" V1.2
 * (22-02-2024). Runs on the bank's own Protean registration and signing certificate.
 *
 * <p>The document leaves these open, so they must be confirmed with the bank's UAT login (see
 * docs/integrations/provider-onboarding.md): that the "header" fields are HTTP headers; the signature
 * algorithm (SHA256withRSA here); and the exact bytes signed (the inputData array as sent, here).
 */
public final class ProteanPanAdapter implements KycProvider {
    static final String PATH = "/TIN/PanInquiryAPIBackEnd";
    static final String SIGNATURE_ALGORITHM = "SHA256withRSA";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Pattern PAN = Pattern.compile("[A-Z]{5}[0-9]{4}[A-Z]");
    private static final DateTimeFormatter DOB = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Map<String, String> EVENTS = Map.of("EA", "AMALGAMATION", "EC", "ACQUISITION", "ED", "DEATH",
            "EI", "DISSOLUTION", "EL", "LIQUIDATED", "EM", "MERGER", "EP", "PARTITION", "ES", "SPLIT", "EU", "UNDER_LIQUIDATION");
    private static final Map<String, String> INVALID = Map.of("F", "FAKE", "X", "DEACTIVATED", "D", "DELETED", "N", "NOT_FOUND");

    private final Map<DeploymentEnvironment, ProviderEndpoint> endpoints;
    private final VendorHttp http;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    public ProteanPanAdapter(Map<DeploymentEnvironment, ProviderEndpoint> endpoints, VendorHttp http, Clock clock) {
        this.endpoints = Map.copyOf(endpoints);
        this.http = http;
        this.clock = clock;
    }

    @Override
    public ProviderId provider() {
        return ProviderId.KYC_PROTEAN_PAN;
    }

    @Override
    public Set<DeploymentEnvironment> supportedEnvironments() {
        return endpoints.keySet();
    }

    @Override
    public CredentialSchema credentialSchema() {
        return new CredentialSchema(List.of(
                new CredentialField("userId", "Protean user ID", CredentialField.Type.TEXT, true),
                new CredentialField("signingCertificate", "Signing certificate (PEM)", CredentialField.Type.CERTIFICATE_FILE, true),
                new CredentialField("signingKey", "Signing private key (PKCS#8 PEM)", CredentialField.Type.PRIVATE_KEY_FILE, true)),
                true, "Protean PAN Verification API Integration document V1.2");
    }

    /**
     * Checks the key and certificate locally, then sends a signed request with no PANs. Protean must
     * answer; only an answer that is not about the login, certificate or balance passes.
     */
    @Override
    public ConnectionTestResult testConnection(TenantContext tenant, ResolvedCredentials credentials) {
        Reply reply = call(tenant, credentials, List.of());
        if (reply.failure() != null) return ConnectionTestResult.failed(reply.failure().safeMessage());
        String code = reply.body().path("response_Code").asText();
        if ("5".equals(code) || "1".equals(code)) {
            return ConnectionTestResult.ok("Protean answered and did not reject the login or certificate. Confirm with one real PAN check.");
        }
        return ConnectionTestResult.failed(failure(code, RawPayload.empty()).safeMessage());
    }

    @Override
    public AdapterResult<KycResult> execute(TenantContext tenant, ResolvedCredentials credentials, KycRequest req, IdempotencyKey key) {
        if (req.docType() != KycRequest.DocType.PAN) return invalid("Protean verifies PAN only");
        String pan = req.docNumber() == null ? "" : req.docNumber().strip().toUpperCase();
        if (!PAN.matcher(pan).matches()) return invalid("PAN format is not valid");
        if (req.nameToMatch() == null || req.nameToMatch().isBlank()) return invalid("Protean needs the applicant's name");
        if (req.dobToMatch() == null) return invalid("Protean needs the applicant's date of birth");
        String name = req.nameToMatch().strip().replaceAll("\\s+", " ");
        if (name.length() > 85 || name.contains("~") || name.contains("^")) return invalid("the name is too long or has characters Protean rejects");

        Map<String, String> record = new LinkedHashMap<>();
        record.put("pan", pan);
        record.put("name", name);
        record.put("fathername", "");
        record.put("dob", DOB.format(req.dobToMatch()));
        Reply reply = call(tenant, credentials, List.of(record));
        if (reply.failure() != null) return cast(reply.failure());

        String code = reply.body().path("response_Code").asText();
        if (!"1".equals(code)) return cast(failure(code, reply.raw()));
        JsonNode out = reply.body().path("outputData");
        // The answer must be for the PAN we asked about: never attach another person's result.
        if (out.size() != 1 || !pan.equals(out.get(0).path("pan").asText())) return badResponse(reply.raw());
        JsonNode r = out.get(0);
        String status = r.path("pan_status").asText();
        VendorRef ref = new VendorRef(reply.transactionId());
        if (INVALID.containsKey(status)) {
            return new AdapterResult.Success<>(new KycResult(false, 0, INVALID.get(status), null), reply.raw(), ref);
        }
        Boolean nameMatch = yesNo(r.path("name").asText());
        Boolean dobMatch = yesNo(r.path("dob").asText());
        String seeding = r.path("seeding_status").asText();
        boolean known = "E".equals(status) || EVENTS.containsKey(status);
        if (!known || nameMatch == null || dobMatch == null || !Set.of("Y", "R", "NA").contains(seeding)) return badResponse(reply.raw());
        KycResult result = new KycResult(true, nameMatch ? 100 : 0, "R".equals(seeding) ? "INOPERATIVE" : "OPERATIVE",
                "NA".equals(seeding) ? null : "Y".equals(seeding), dobMatch, EVENTS.get(status));
        return new AdapterResult.Success<>(result, reply.raw(), ref);
    }

    private record Reply(JsonNode body, RawPayload raw, String transactionId, AdapterResult.Failure<Object> failure) {
        static Reply failed(ErrorClass cls, String code, String message) {
            return new Reply(null, RawPayload.empty(), null, new AdapterResult.Failure<>(cls, code, message, RawPayload.empty()));
        }
    }

    private Reply call(TenantContext tenant, ResolvedCredentials credentials, List<Map<String, String>> records) {
        ProviderEndpoint endpoint = endpoints.get(credentialsEnvironment(tenant, credentials));
        if (endpoint == null) return Reply.failed(ErrorClass.NOT_CONFIGURED, "CVP-NO-ENDPOINT", "no Protean address is configured for this environment");
        String userId = credentials.get("userId").map(c -> new String(c).strip()).orElse("");
        // Protean's own tables disagree on the length (8, 10 and 12); 12 is what error 15 enforces.
        if (!userId.matches("[A-Za-z0-9]{1,12}")) return Reply.failed(ErrorClass.AUTH, "CVP-USER-ID", "the Protean user ID should be up to 12 letters and digits");

        String signature;
        String inputData;
        try {
            inputData = json.writeValueAsString(records);
            X509Certificate cert = PemKeys.certificate(credentials.get("signingCertificate").orElse(new char[0]));
            PrivateKey signingKey = PemKeys.privateKey(credentials.get("signingKey").orElse(new char[0]));
            if (!PemKeys.matches(signingKey, cert)) return Reply.failed(ErrorClass.AUTH, "CVP-KEY-MISMATCH", "the private key does not belong to the signing certificate");
            if (clock.instant().isAfter(cert.getNotAfter().toInstant())) return Reply.failed(ErrorClass.AUTH, "CVP-CERT-EXPIRED", "the signing certificate has expired");
            if (clock.instant().isBefore(cert.getNotBefore().toInstant())) return Reply.failed(ErrorClass.AUTH, "CVP-CERT-NOT-YET", "the signing certificate is not valid yet");
            Signature s = Signature.getInstance(SIGNATURE_ALGORITHM);
            s.initSign(signingKey);
            s.update(inputData.getBytes(StandardCharsets.UTF_8));
            signature = Base64.getEncoder().encodeToString(s.sign());
        } catch (GeneralSecurityException e) {
            return Reply.failed(ErrorClass.AUTH, "CVP-KEY-FORMAT", "cannot read the signing certificate or private key; both must be PEM files");
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot build request", e);
        }
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), IST).truncatedTo(ChronoUnit.SECONDS);
        // Letters, digits, colon and underscore only, at most 50 characters, unique per request.
        String txn = userId + ":" + UUID.randomUUID().toString().replace("-", "");
        // inputData is spliced in as the exact text that was signed.
        String body = "{\"inputData\":" + inputData + ",\"signature\":\"" + signature + "\"}";
        HttpRequest request = HttpRequest.newBuilder(endpoint.resolve(PATH)).timeout(VendorHttp.REQUEST_TIMEOUT)
                .header("Content-Type", "application/json").header("User_ID", userId)
                .header("Records_count", Integer.toString(records.size()))
                .header("Request_time", now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .header("Transaction_ID", txn).header("Version", "4")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try {
            HttpResponse<byte[]> res = http.send(request);
            RawPayload raw = new RawPayload("application/json", res.body());
            if (res.statusCode() == 401 || res.statusCode() == 403) return Reply.failed(ErrorClass.AUTH, "HTTP-" + res.statusCode(), "Protean refused access; check the login and IP whitelisting");
            if (res.statusCode() != 200) return Reply.failed(ErrorClass.VENDOR_DOWN, "HTTP-" + res.statusCode(), "Protean returned HTTP " + res.statusCode());
            JsonNode parsed = json.readTree(res.body());
            if (parsed == null || !parsed.has("response_Code")) return Reply.failed(ErrorClass.VENDOR_DOWN, "CVP-BAD-RESPONSE", "Protean's answer was not in the documented format");
            return new Reply(parsed, raw, txn, null);
        } catch (VendorHttp.VendorUnreachable e) {
            return Reply.failed(e.cls(), "CVP-UNREACHABLE", e.getMessage());
        } catch (IOException e) {
            return Reply.failed(ErrorClass.VENDOR_DOWN, "CVP-BAD-RESPONSE", "Protean's answer was not in the documented format");
        }
    }

    private static DeploymentEnvironment credentialsEnvironment(TenantContext tenant, ResolvedCredentials c) {
        return c.environment().orElse(tenant.environment());
    }

    /** Response codes from the V1.2 document. */
    private static AdapterResult.Failure<Object> failure(String code, RawPayload raw) {
        ErrorClass cls;
        String message;
        switch (code) {
            case "3" -> { cls = ErrorClass.AUTH; message = "Protean could not authenticate this login or signature"; }
            case "4" -> { cls = ErrorClass.AUTH; message = "this Protean user is not authorised for the API"; }
            case "6" -> { cls = ErrorClass.AUTH; message = "the Protean registration has expired; renew it"; }
            case "8" -> { cls = ErrorClass.AUTH; message = "the bank's Protean balance is too low; add funds"; }
            case "15" -> { cls = ErrorClass.AUTH; message = "Protean does not recognise this user ID"; }
            case "16" -> { cls = ErrorClass.AUTH; message = "the certificate issuer's revocation list has expired; contact Protean"; }
            case "17" -> { cls = ErrorClass.AUTH; message = "the Protean user ID is deactivated"; }
            case "18" -> { cls = ErrorClass.AUTH; message = "the signing certificate is not the one registered with Protean"; }
            case "2", "23" -> { cls = ErrorClass.RETRYABLE; message = "Protean had a system error; try again"; }
            case "24", "33" -> { cls = ErrorClass.RETRYABLE; message = "Protean rejected the request time or number; try again"; }
            case "22", "27", "29" -> { cls = ErrorClass.INVALID_INPUT; message = "Protean rejected the PAN, name or date of birth format"; }
            default -> { cls = ErrorClass.FINAL; message = "Protean rejected the request (code " + (code.matches("\\d{1,3}") ? code : "unknown") + ")"; }
        }
        return new AdapterResult.Failure<>(cls, "PROTEAN-" + (code.matches("\\d{1,3}") ? code : "UNKNOWN"), message, raw);
    }

    private static Boolean yesNo(String v) {
        return "Y".equals(v) ? Boolean.TRUE : "N".equals(v) ? Boolean.FALSE : null;
    }

    private static AdapterResult<KycResult> invalid(String message) {
        return new AdapterResult.Failure<>(ErrorClass.INVALID_INPUT, "CVP-INPUT", message, RawPayload.empty());
    }

    private static AdapterResult<KycResult> badResponse(RawPayload raw) {
        return new AdapterResult.Failure<>(ErrorClass.VENDOR_DOWN, "CVP-BAD-RESPONSE", "Protean's answer was not in the documented format", raw);
    }

    private static AdapterResult<KycResult> cast(AdapterResult.Failure<Object> f) {
        return new AdapterResult.Failure<>(f.cls(), f.vendorCode(), f.safeMessage(), f.raw());
    }
}
