package com.cvp.adapters.aa.setu;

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
import com.cvp.core.port.AaConsentRequest;
import com.cvp.core.port.AaResult;
import com.cvp.core.port.AccountAggregatorFiu;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Account Aggregator through Setu's FIU gateway, built from the public docs at
 * docs.setu.co/data/account-aggregator. The bank is the FIU; these are its Bridge credentials.
 *
 * <p>Polls instead of using webhooks: Setu's docs describe no signature on notifications, so an inbound
 * call could not be trusted. Points the docs leave open are in docs/integrations/provider-onboarding.md.
 */
public final class SetuAaAdapter implements AccountAggregatorFiu {
    /** api: consent and data calls. login: exchanges the client id and secret for a token. */
    public record Endpoints(ProviderEndpoint api, ProviderEndpoint login) {}

    static final Duration POLL_AFTER = Duration.ofSeconds(30);
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private static final Pattern MOBILE_VUA = Pattern.compile("[6-9][0-9]{9}(@[a-z0-9-]{2,30})?");
    private final Map<DeploymentEnvironment, Endpoints> endpoints;
    private final VendorHttp http;
    private final ObjectMapper json = new ObjectMapper();

    public SetuAaAdapter(Map<DeploymentEnvironment, Endpoints> endpoints, VendorHttp http) {
        this.endpoints = Map.copyOf(endpoints);
        this.http = http;
    }

    @Override
    public ProviderId provider() {
        return ProviderId.AA_SETU;
    }

    @Override
    public Set<DeploymentEnvironment> supportedEnvironments() {
        return endpoints.keySet();
    }

    @Override
    public CredentialSchema credentialSchema() {
        return new CredentialSchema(List.of(
                new CredentialField("clientId", "Client ID", CredentialField.Type.TEXT, true),
                new CredentialField("clientSecret", "Client secret", CredentialField.Type.SECRET, true),
                new CredentialField("productInstanceId", "Product instance ID", CredentialField.Type.TEXT, true)),
                true, "Setu Account Aggregator quickstart (docs.setu.co)");
    }

    /** Logs in, then looks up a consent that cannot exist: "not found" proves the token and product work. */
    @Override
    public ConnectionTestResult testConnection(TenantContext tenant, ResolvedCredentials credentials) {
        try {
            Session s = login(tenant, credentials);
            Reply r = s.get("/v2/consents/" + UUID.randomUUID());
            if (r.status() == 404) return ConnectionTestResult.ok("Setu accepted the client ID, secret and product.");
            throw r.asProblem();
        } catch (Problem p) {
            return ConnectionTestResult.failed(p.getMessage());
        }
    }

    @Override
    public AdapterResult<AaResult> execute(TenantContext tenant, ResolvedCredentials credentials, AaConsentRequest req, IdempotencyKey key) {
        if (req.customerVua() == null || !MOBILE_VUA.matcher(req.customerVua()).matches()) {
            return new AdapterResult.Failure<>(ErrorClass.INVALID_INPUT, "CVP-INPUT", "the applicant needs a valid mobile number", RawPayload.empty());
        }
        try {
            Session s = login(tenant, credentials);
            ObjectNode body = json.createObjectNode();
            body.set("consentDuration", unitValue("DAY", 1));
            body.put("consentMode", "STORE").put("fetchType", req.fetchType());
            body.putArray("consentTypes").add("PROFILE").add("SUMMARY").add("TRANSACTIONS");
            var types = body.putArray("fiTypes");
            req.fiTypes().forEach(types::add);
            body.put("vua", req.customerVua());
            ObjectNode purpose = body.putObject("purpose");
            purpose.put("code", req.purposeCode()).put("refUri", "https://api.rebit.org.in/aa/purpose/" + req.purposeCode() + ".xml")
                    .put("text", "One-time consent to assess a loan application");
            purpose.putObject("category").put("type", "string");
            body.set("dataRange", range(req));
            body.set("dataLife", unitValue("DAY", 1));
            body.set("frequency", unitValue("DAILY", 1));
            body.putArray("context");
            Reply r = s.post("/v2/consents", body);
            if (!r.ok()) throw r.asProblem();
            String id = r.id();
            return new AdapterResult.Pending<>(new VendorRef("C:" + id), POLL_AFTER, approvalUrl(r.body().path("url").asText(), s.endpoints()));
        } catch (Problem p) {
            return p.toFailure();
        }
    }

    @Override
    public AdapterResult<AaResult> poll(TenantContext tenant, ResolvedCredentials credentials, VendorRef ref, AaConsentRequest req) {
        String[] parts = ref.value().split(":");
        try {
            if (parts.length < 2 || !ID.matcher(parts[1]).matches() || (parts.length == 3 && !ID.matcher(parts[2]).matches())) {
                throw new Problem(ErrorClass.FINAL, "CVP-BAD-REF", "the stored consent reference is not valid");
            }
            Session s = login(tenant, credentials);
            return "S".equals(parts[0]) && parts.length == 3 ? pollSession(s, parts[1], parts[2], req) : pollConsent(s, parts[1], req);
        } catch (Problem p) {
            return p.toFailure();
        }
    }

    private AdapterResult<AaResult> pollConsent(Session s, String consentId, AaConsentRequest req) throws Problem {
        Reply r = s.get("/v2/consents/" + consentId);
        if (!r.ok()) throw r.asProblem();
        String status = r.body().path("status").asText();
        switch (status) {
            case "PENDING", "PAUSED" -> {
                return new AdapterResult.Pending<>(new VendorRef("C:" + consentId), POLL_AFTER);
            }
            case "ACTIVE", "APPROVED" -> {
                ObjectNode body = json.createObjectNode().put("consentId", consentId).put("format", "json");
                body.set("dataRange", range(req));
                Reply created = s.post("/v2/sessions", body);
                if (!created.ok()) throw created.asProblem();
                return new AdapterResult.Pending<>(new VendorRef("S:" + consentId + ":" + created.id()), POLL_AFTER);
            }
            case "REJECTED" -> throw new Problem(ErrorClass.CONSENT, "SETU-REJECTED", "the applicant declined to share bank statements");
            case "REVOKED" -> throw new Problem(ErrorClass.CONSENT, "SETU-REVOKED", "the applicant revoked the bank statement consent");
            case "EXPIRED" -> throw new Problem(ErrorClass.RETRYABLE, "SETU-EXPIRED", "the consent request expired; send a new one");
            default -> throw badResponse();
        }
    }

    private AdapterResult<AaResult> pollSession(Session s, String consentId, String sessionId, AaConsentRequest req) throws Problem {
        Reply r = s.get("/v2/sessions/" + sessionId);
        if (!r.ok()) throw r.asProblem();
        switch (r.body().path("status").asText()) {
            // PARTIAL: some accounts are still loading. Wait, so income is never judged on part of the data.
            case "PENDING", "PARTIAL" -> {
                return new AdapterResult.Pending<>(new VendorRef("S:" + consentId + ":" + sessionId), POLL_AFTER);
            }
            case "COMPLETED" -> {
                if (!consentId.equals(r.body().path("consentId").asText())) throw badResponse();
                List<AaResult.Statement> statements = StatementReader.read(r.body().path("fips"), req.from(), req.to());
                if (statements.isEmpty()) throw new Problem(ErrorClass.RETRYABLE, "SETU-NO-DATA", "no bank account data was returned; send a new request");
                return new AdapterResult.Success<>(new AaResult(consentId, "ACTIVE", statements),
                        new RawPayload("application/json", r.raw()), new VendorRef("S:" + consentId + ":" + sessionId));
            }
            case "EXPIRED", "FAILED" -> throw new Problem(ErrorClass.RETRYABLE, "SETU-SESSION", "the bank did not deliver the data in time; send a new request");
            default -> throw badResponse();
        }
    }

    private ObjectNode range(AaConsentRequest req) {
        return json.createObjectNode().put("from", start(req.from())).put("to", start(req.to()));
    }

    private static String start(LocalDate d) {
        return d.atStartOfDay(ZoneOffset.UTC).toInstant().toString();
    }

    private ObjectNode unitValue(String unit, int value) {
        return json.createObjectNode().put("unit", unit).put("value", value);
    }

    /** The applicant is sent here, so only a link on Setu's own domain (or our simulator) is accepted. */
    private static String approvalUrl(String url, Endpoints e) throws Problem {
        try {
            URI u = URI.create(url);
            boolean own = e.api().simulated() ? e.api().baseUrl().getHost().equals(u.getHost())
                    : "https".equals(u.getScheme()) && u.getHost() != null && (u.getHost().equals("setu.co") || u.getHost().endsWith(".setu.co"));
            if (own && u.getUserInfo() == null) return u.toString();
        } catch (IllegalArgumentException ignored) {
            // falls through
        }
        throw new Problem(ErrorClass.FINAL, "CVP-BAD-URL", "Setu returned an approval link we do not recognise");
    }

    private Session login(TenantContext tenant, ResolvedCredentials c) throws Problem {
        Endpoints e = endpoints.get(c.environment().orElse(tenant.environment()));
        if (e == null) throw new Problem(ErrorClass.NOT_CONFIGURED, "CVP-NO-ENDPOINT", "no Setu address is configured for this environment");
        String product = text(c, "productInstanceId");
        String clientId = text(c, "clientId");
        String secret = text(c, "clientSecret");
        if (!product.matches("[A-Za-z0-9-]{1,100}") || clientId.isEmpty() || secret.isEmpty()) {
            throw new Problem(ErrorClass.AUTH, "CVP-CREDENTIALS", "the client ID, secret or product instance ID is missing or malformed");
        }
        ObjectNode body = json.createObjectNode().put("clientID", clientId).put("grant_type", "client_credentials").put("secret", secret);
        Reply r = send(HttpRequest.newBuilder(e.login().baseUrl()).header("client", "bridge"), body);
        if (r.status() == 400 || r.status() == 401 || r.status() == 403) {
            throw new Problem(ErrorClass.AUTH, "SETU-LOGIN", "Setu did not accept the client ID or secret");
        }
        if (!r.ok()) throw r.asProblem();
        String token = r.body().path("access_token").asText(r.body().path("data").path("token").asText(""));
        if (!token.matches("[A-Za-z0-9._~+/=-]{8,8192}")) throw badResponse();
        return new Session(e, token, product);
    }

    private static String text(ResolvedCredentials c, String key) {
        return c.get(key).map(v -> new String(v).strip()).orElse("");
    }

    private final class Session {
        private final Endpoints endpoints;
        private final String token;
        private final String product;

        Session(Endpoints endpoints, String token, String product) {
            this.endpoints = endpoints;
            this.token = token;
            this.product = product;
        }

        Endpoints endpoints() {
            return endpoints;
        }

        Reply get(String path) throws Problem {
            return send(request(path), null);
        }

        Reply post(String path, ObjectNode body) throws Problem {
            return send(request(path), body);
        }

        private HttpRequest.Builder request(String path) {
            return HttpRequest.newBuilder(endpoints.api().resolve(path)).header("Authorization", "Bearer " + token)
                    .header("x-product-instance-id", product);
        }
    }

    private Reply send(HttpRequest.Builder b, ObjectNode body) throws Problem {
        b.timeout(VendorHttp.REQUEST_TIMEOUT).header("Accept", "application/json");
        if (body == null) b.GET();
        else b.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        try {
            HttpResponse<byte[]> res = http.send(b.build());
            JsonNode parsed;
            try {
                parsed = json.readTree(res.body());
            } catch (IOException e) {
                if (res.statusCode() / 100 == 2) throw badResponse();
                parsed = null;
            }
            return new Reply(res.statusCode(), parsed == null ? json.createObjectNode() : parsed, res.body());
        } catch (VendorHttp.VendorUnreachable e) {
            throw new Problem(e.cls(), "CVP-UNREACHABLE", e.getMessage());
        }
    }

    private record Reply(int status, JsonNode body, byte[] raw) {
        boolean ok() {
            return status / 100 == 2;
        }

        String id() throws Problem {
            String id = body.path("id").asText();
            if (!ID.matcher(id).matches()) throw badResponse();
            return id;
        }

        Problem asProblem() {
            return switch (status) {
                case 401, 403 -> new Problem(ErrorClass.AUTH, "SETU-" + status, "Setu refused access; check the product instance ID");
                case 429 -> new Problem(ErrorClass.VENDOR_DOWN, "SETU-429", "Setu is limiting requests; try again shortly");
                case 400, 404, 422 -> new Problem(ErrorClass.FINAL, "SETU-" + status, "Setu rejected the request (HTTP " + status + ")");
                default -> new Problem(ErrorClass.VENDOR_DOWN, "SETU-" + status, "Setu returned HTTP " + status);
            };
        }
    }

    private static Problem badResponse() {
        return new Problem(ErrorClass.VENDOR_DOWN, "CVP-BAD-RESPONSE", "Setu's answer was not in the documented format");
    }

    private static final class Problem extends Exception {
        private final ErrorClass cls;
        private final String code;

        Problem(ErrorClass cls, String code, String message) {
            super(message);
            this.cls = cls;
            this.code = code;
        }

        <T> AdapterResult<T> toFailure() {
            return new AdapterResult.Failure<>(cls, code, getMessage(), RawPayload.empty());
        }
    }
}
