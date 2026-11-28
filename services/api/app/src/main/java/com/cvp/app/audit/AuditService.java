package com.cvp.app.audit;

import com.cvp.app.tenancy.TenantHolder;
import com.cvp.core.audit.AuditChain;
import com.cvp.core.audit.CanonicalJson;
import com.cvp.core.pii.PiiMasker;
import com.cvp.core.tenancy.TenantContext;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Appends to the per-tenant hash chain in the same transaction as the business change, so an
 * action and its audit event commit or roll back together.
 */
@Service
public class AuditService {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AuditService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long append(String action, String targetType, Object targetId, Map<String, ?> details) {
        TenantContext t = TenantHolder.require();
        String detailsJson = CanonicalJson.write(details == null ? Map.of() : details);
        if (PiiMasker.containsPiiInValues(details)) {
            throw new IllegalArgumentException("audit details must not contain PII (action " + action + ")");
        }
        jdbc.update("INSERT INTO audit_chain_head (tenant_id, seq, hash) VALUES (?, 0, ?) ON CONFLICT DO NOTHING",
                t.tenantId().value(), AuditChain.GENESIS);
        Map<String, Object> head = jdbc.queryForMap("SELECT seq, hash FROM audit_chain_head WHERE tenant_id = ? FOR UPDATE",
                t.tenantId().value());
        long seq = ((Number) head.get("seq")).longValue() + 1;
        String prev = ((String) head.get("hash")).trim();
        Instant at = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String target = targetId == null ? null : targetId.toString();
        Map<String, Object> event = canonicalEvent(t.tenantId().toString(), seq, at, t.actor(), "USER", action, targetType, target, detailsJson);
        String hash = AuditChain.hash(prev, event);
        jdbc.update("""
                INSERT INTO audit_event (tenant_id, seq, at, actor, actor_type, action, target_type, target_id,
                                         details_canonical, prev_hash, hash)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                t.tenantId().value(), seq, Timestamp.from(at), t.actor(), "USER", action, targetType, target, detailsJson, prev, hash);
        jdbc.update("UPDATE audit_chain_head SET seq = ?, hash = ? WHERE tenant_id = ?", seq, hash, t.tenantId().value());
        return seq;
    }

    public record VerifyResult(boolean intact, long events, Long firstBrokenSeq, String headHash) {}

    /** Recomputes the whole chain for the current tenant. Hourly anchoring to WORM storage is a TODO. */
    @Transactional(readOnly = true)
    public VerifyResult verify() {
        TenantContext t = TenantHolder.require();
        List<AuditChain.Link> links = new ArrayList<>();
        jdbc.query("""
                SELECT seq, at, actor, actor_type, action, target_type, target_id, details_canonical, prev_hash, hash
                FROM audit_event WHERE tenant_id = ? ORDER BY seq""", rs -> {
            Instant at = rs.getTimestamp("at").toInstant();
            Map<String, Object> ev = canonicalEvent(t.tenantId().toString(), rs.getLong("seq"), at, rs.getString("actor"),
                    rs.getString("actor_type"), rs.getString("action"), rs.getString("target_type"), rs.getString("target_id"),
                    rs.getString("details_canonical"));
            links.add(new AuditChain.Link(rs.getLong("seq"), rs.getString("prev_hash").trim(), rs.getString("hash").trim(), ev));
        }, t.tenantId().value());
        Optional<Long> brk = AuditChain.firstBreak(links);
        String head = links.isEmpty() ? AuditChain.GENESIS : links.getLast().hash();
        return new VerifyResult(brk.isEmpty(), links.size(), brk.orElse(null), head);
    }

    private static Map<String, Object> canonicalEvent(String tenant, long seq, Instant at, String actor, String actorType,
                                                      String action, String targetType, String targetId, String detailsJson) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tenantId", tenant);
        m.put("seq", seq);
        m.put("at", at.truncatedTo(ChronoUnit.MICROS));
        m.put("actor", actor);
        m.put("actorType", actorType);
        m.put("action", action);
        m.put("targetType", targetType);
        m.put("targetId", targetId);
        m.put("details", detailsJson);
        return m;
    }
}
