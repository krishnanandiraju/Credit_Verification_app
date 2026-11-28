package com.cvp.app.applicant;

import com.cvp.app.audit.AuditService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.app.web.NotFoundException;
import com.cvp.core.crypto.BlindIndex;
import com.cvp.core.crypto.FieldCipher;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Applicant PII is encrypted per field (tenant DEK); PAN and mobile get blind indexes for lookup. */
@Service
public class ApplicantService {
    public record NewApplicant(String fullName, LocalDate dateOfBirth, String gender, String pan, String mobile, String address) {}

    public record Applicant(UUID id, String fullName, LocalDate dateOfBirth, String gender, String pan, String mobile,
                            String address, String aadhaarLast4) {}

    private final JdbcTemplate jdbc;
    private final FieldCipher cipher;
    private final BlindIndex bidx;
    private final AuditService audit;

    public ApplicantService(JdbcTemplate jdbc, FieldCipher cipher, BlindIndex bidx, AuditService audit) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.bidx = bidx;
        this.audit = audit;
    }

    @Transactional
    public UUID create(NewApplicant a) {
        TenantContext t = TenantHolder.require();
        TenantId tid = t.tenantId();
        UUID id = UUID.randomUUID();
        String pan = a.pan() == null ? null : a.pan().strip().toUpperCase(Locale.ROOT);
        jdbc.update("""
                INSERT INTO applicant (id, tenant_id, full_name_enc, dob_enc, gender, pan_enc, pan_bidx, mobile_enc,
                                       mobile_bidx, address_enc, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                id, tid.value(), cipher.encrypt(tid, "applicant.full_name", a.fullName()),
                cipher.encrypt(tid, "applicant.dob", a.dateOfBirth() == null ? null : a.dateOfBirth().toString()),
                a.gender(), cipher.encrypt(tid, "applicant.pan", pan), bidx.of(tid, "pan", pan),
                cipher.encrypt(tid, "applicant.mobile", a.mobile()), bidx.of(tid, "mobile", a.mobile()),
                cipher.encrypt(tid, "applicant.address", a.address()), t.actor());
        audit.append("APPLICANT_CREATED", "applicant", id, Map.of("hasPan", pan != null, "hasMobile", a.mobile() != null));
        return id;
    }

    /** Every read of decrypted PII is audited (who viewed which applicant). */
    @Transactional
    public Applicant get(UUID id, String reason) {
        TenantId tid = TenantHolder.require().tenantId();
        List<Applicant> rows = jdbc.query("""
                SELECT id, full_name_enc, dob_enc, gender, pan_enc, mobile_enc, address_enc, aadhaar_last4
                FROM applicant WHERE id = ?""", (rs, i) -> {
            String dob = cipher.decrypt(tid, "applicant.dob", rs.getBytes("dob_enc"));
            return new Applicant(rs.getObject("id", UUID.class),
                    cipher.decrypt(tid, "applicant.full_name", rs.getBytes("full_name_enc")),
                    dob == null ? null : LocalDate.parse(dob), rs.getString("gender"),
                    cipher.decrypt(tid, "applicant.pan", rs.getBytes("pan_enc")),
                    cipher.decrypt(tid, "applicant.mobile", rs.getBytes("mobile_enc")),
                    cipher.decrypt(tid, "applicant.address", rs.getBytes("address_enc")),
                    rs.getString("aadhaar_last4"));
        }, id);
        if (rows.isEmpty()) throw new NotFoundException("applicant");
        audit.append("PII_VIEWED", "applicant", id, Map.of("reason", reason));
        return rows.getFirst();
    }

    @Transactional(readOnly = true)
    public List<UUID> findByPan(String pan) {
        TenantId tid = TenantHolder.require().tenantId();
        return jdbc.queryForList("SELECT id FROM applicant WHERE tenant_id = ? AND pan_bidx = ?", UUID.class,
                tid.value(), bidx.of(tid, "pan", pan));
    }

    @Transactional(readOnly = true)
    public boolean exists(UUID id) {
        return !jdbc.queryForList("SELECT 1 FROM applicant WHERE id = ?", Integer.class, id).isEmpty();
    }
}
