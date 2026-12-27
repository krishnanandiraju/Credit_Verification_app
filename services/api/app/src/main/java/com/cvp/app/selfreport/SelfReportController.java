package com.cvp.app.selfreport;

import com.cvp.app.config.SelfServiceProperties;
import com.cvp.app.web.Roles;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SelfReportController {
    static final String BASE = "/api/v1/me/credit-reports";

    /** Individuals' PANs have P as the fourth letter. Names are in Latin script, as on a PAN card. */
    public record Start(@NotBlank @Size(max = 200) @Pattern(regexp = "[\\p{IsLatin} .'-]+") String fullName, @NotNull @Past LocalDate dateOfBirth,
                        @NotNull @Pattern(regexp = "[A-Za-z]{3}[Pp][A-Za-z][0-9]{4}[A-Za-z]") String pan,
                        @NotNull @Pattern(regexp = "[6-9][0-9]{9}") String mobile,
                        @NotBlank String noticeVersion, @AssertTrue boolean consent) {
        @Override
        public String toString() {
            return "Start[redacted]";
        }
    }

    public record Verify(@NotNull @Pattern(regexp = "[0-9]{4,8}") String otp) {
        @Override
        public String toString() {
            return "Verify[redacted]";
        }
    }

    private final SelfReportService reports;
    private final SelfReportPdf pdf;
    private final SelfServiceProperties selfService;

    public SelfReportController(SelfReportService reports, SelfReportPdf pdf, SelfServiceProperties selfService) {
        this.reports = reports;
        this.pdf = pdf;
        this.selfService = selfService;
    }

    /** Public: tells the static page where to sign in. */
    @GetMapping("/my-report/config")
    public Map<String, Object> pageConfig() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", selfService.issuer() != null);
        if (selfService.issuer() != null) {
            m.put("issuer", selfService.issuer());
            m.put("clientId", selfService.clientId());
        }
        return m;
    }

    @GetMapping("/api/v1/me/credit-report-notice")
    @PreAuthorize(Roles.BORROWER)
    public Map<String, Object> notice() {
        return Map.of("version", SelfReportNotice.VERSION, "text", SelfReportNotice.TEXT, "available", reports.available());
    }

    @PostMapping(BASE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Roles.BORROWER)
    public SelfReportService.View start(@Valid @RequestBody Start r) {
        return reports.start(new SelfReportService.NewRequest(r.fullName().strip(), r.dateOfBirth(), r.pan(), r.mobile(), r.noticeVersion()));
    }

    @PostMapping(BASE + "/{id}/verify")
    @PreAuthorize(Roles.BORROWER)
    public SelfReportService.View verify(@PathVariable UUID id, @Valid @RequestBody Verify v) {
        return reports.verify(id, v.otp().toCharArray());
    }

    @GetMapping(BASE)
    @PreAuthorize(Roles.BORROWER)
    public List<SelfReportService.View> list() {
        return reports.list();
    }

    @GetMapping(BASE + "/{id}")
    @PreAuthorize(Roles.BORROWER)
    public SelfReportService.Document view(@PathVariable UUID id) {
        return reports.document(id, false);
    }

    @GetMapping(BASE + "/{id}/pdf")
    @PreAuthorize(Roles.BORROWER)
    public ResponseEntity<byte[]> download(@PathVariable UUID id) {
        byte[] body = pdf.render(reports.document(id, true));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"my-credit-report.pdf\"").body(body);
    }

    @DeleteMapping(BASE + "/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(Roles.BORROWER)
    public void delete(@PathVariable UUID id) {
        reports.delete(id);
    }
}
