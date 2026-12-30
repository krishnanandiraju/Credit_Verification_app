package com.cvp.app.approvals;

import com.cvp.app.audit.AuditService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.BusinessRuleException;
import com.cvp.app.web.NotFoundException;
import com.cvp.core.audit.CanonicalJson;
import com.cvp.core.crypto.FieldCipher;
import com.cvp.core.crypto.Hashing;
import com.cvp.core.tenancy.TenantContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maker-checker. Rules: checker is a different user from the maker (also a DB CHECK), checker holds
 * the handler's role, request is unexpired, payload hash still matches, one open request per target.
 */
@Service
public class ApprovalService {
    public static final Duration TTL = Duration.ofHours(72);

    public record ApprovalView(UUID id, String type, String targetId, String status, String maker, Instant madeAt,
                               Instant expiresAt, String checker, Instant checkedAt, Map<String, Object> payload) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final FieldCipher cipher;
    private final ObjectMapper json;
    private final Clock clock;
    private final Map<String, ApprovalHandler> handlers;

    public ApprovalService(JdbcTemplate jdbc, AuditService audit, FieldCipher cipher, ObjectMapper json, Clock clock,
                           List<ApprovalHandler> handlers) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.cipher = cipher;
        this.json = json;
        this.clock = clock;
        this.handlers = handlers.stream().collect(Collectors.toMap(ApprovalHandler::type, Function.identity()));
    }

    @Transactional
    public UUID propose(String type, String targetId, Map<String, Object> payload) {
        TenantContext t = TenantHolder.require();
        if (!handlers.containsKey(type)) throw new IllegalArgumentException("unknown approval type " + type);
        String canonical = CanonicalJson.write(payload);
        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        try {
            jdbc.update("""
                    INSERT INTO approval_request (id, tenant_id, type, target_id, payload_canonical, payload_sha256, status,
                                                  maker, made_at, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?)""",
                    id, t.tenantId().value(), type, targetId, canonical, Hashing.sha256Hex(canonical), t.actor(),
                    Timestamp.from(now), Timestamp.from(now.plus(TTL)));
        } catch (DuplicateKeyException e) {
            throw new BusinessRuleException("APPROVAL_ALREADY_PENDING", "an approval request for this item is already pending");
        }
        audit.append("APPROVAL_REQUESTED", "approval", id, Map.of("type", type, "targetId", targetId,
                "payloadSha256", Hashing.sha256Hex(canonical)));
        return id;
    }

    /** Returns the status the request ended in. EXPIRED means nothing was applied. */
    @Transactional
    public String approve(UUID id, String note) {
        return decide(id, note, true);
    }

    /** Returns the status the request ended in, as for {@link #approve}. */
    @Transactional
    public String reject(UUID id, String note) {
        return decide(id, note, false);
    }

    private String decide(UUID id, String note, boolean approve) {
        TenantContext t = TenantHolder.require();
        var rows = jdbc.queryForList("SELECT type, target_id, payload_canonical, payload_sha256, status, maker, expires_at "
                + "FROM approval_request WHERE id = ? FOR UPDATE", id);
        if (rows.isEmpty()) throw new NotFoundException("approval");
        Map<String, Object> r = rows.getFirst();
        ApprovalHandler h = handlers.get((String) r.get("type"));
        if (!"PENDING".equals(r.get("status"))) throw new BusinessRuleException("APPROVAL_NOT_PENDING", "approval is " + r.get("status"));
        Instant now = clock.instant();
        if (!now.isBefore(((Timestamp) r.get("expires_at")).toInstant())) {
            jdbc.update("UPDATE approval_request SET status = 'EXPIRED' WHERE id = ?", id);
            audit.append("APPROVAL_EXPIRED", "approval", id, Map.of());
            h.onReject(id, parse((String) r.get("payload_canonical")));
            return "EXPIRED"; // not an exception: that would roll the expiry back
        }
        String maker = (String) r.get("maker");
        if (maker.equals(t.actor())) throw new BusinessRuleException("SELF_APPROVAL_FORBIDDEN", "maker cannot approve or reject their own request");
        if (!hasRole(h.checkerRole())) throw new BusinessRuleException("CHECKER_ROLE_REQUIRED", "requires role " + h.checkerRole());
        String canonical = (String) r.get("payload_canonical");
        if (!Hashing.sha256Hex(canonical).equals(((String) r.get("payload_sha256")).trim())) {
            throw new IllegalStateException("approval payload hash mismatch");
        }
        jdbc.update("UPDATE approval_request SET status = ?, checker = ?, checked_at = ?, checker_note_enc = ? WHERE id = ?",
                approve ? "APPROVED" : "REJECTED", t.actor(), Timestamp.from(now),
                cipher.encrypt(t.tenantId(), "approval.note", note), id);
        Map<String, Object> payload = parse(canonical);
        audit.append(approve ? "APPROVAL_APPROVED" : "APPROVAL_REJECTED", "approval", id,
                Map.of("type", h.type(), "targetId", r.get("target_id"), "maker", maker));
        if (approve) h.apply(id, maker, payload); else h.onReject(id, payload);
        return approve ? "APPROVED" : "REJECTED";
    }

    @Transactional(readOnly = true)
    public List<ApprovalView> list(String status) {
        return jdbc.query("""
                SELECT id, type, target_id, status, maker, made_at, expires_at, checker, checked_at, payload_canonical
                FROM approval_request WHERE status = ? ORDER BY made_at""", (rs, i) -> new ApprovalView(
                rs.getObject("id", UUID.class), rs.getString("type"), rs.getString("target_id"), rs.getString("status"),
                rs.getString("maker"), rs.getTimestamp("made_at").toInstant(), rs.getTimestamp("expires_at").toInstant(),
                rs.getString("checker"), rs.getTimestamp("checked_at") == null ? null : rs.getTimestamp("checked_at").toInstant(),
                parse(rs.getString("payload_canonical"))), status);
    }

    private Map<String, Object> parse(String canonical) {
        try {
            return json.readValue(canonical, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException("bad approval payload", e);
        }
    }

    private static boolean hasRole(String role) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return false;
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(("ROLE_" + role)::equals);
    }
}
