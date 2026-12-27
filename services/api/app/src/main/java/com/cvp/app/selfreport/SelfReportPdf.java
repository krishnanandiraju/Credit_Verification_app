package com.cvp.app.selfreport;

import com.cvp.core.port.BureauReport;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Renders the normalised report. Built-in PDF fonts only, so amounts say "INR" instead of the rupee sign. */
@Component
public class SelfReportPdf {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final Font TITLE = new Font(Font.HELVETICA, 18, Font.BOLD);
    private static final Font HEADING = new Font(Font.HELVETICA, 12, Font.BOLD);
    private static final Font BODY = new Font(Font.HELVETICA, 9);
    private static final Font BOLD = new Font(Font.HELVETICA, 9, Font.BOLD);
    private static final Font SAMPLE = new Font(Font.HELVETICA, 10, Font.BOLD, Color.WHITE);

    public byte[] render(SelfReportService.Document d) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document pdf = new Document(PageSize.A4, 40, 40, 40, 40);
        PdfWriter.getInstance(pdf, out);
        pdf.addTitle("Credit report");
        pdf.open();
        BureauReport r = d.report();
        if (d.request().sampleData()) {
            PdfPTable banner = table(1);
            PdfPCell c = new PdfPCell(new Phrase("SAMPLE DATA. This is not a real credit report.", SAMPLE));
            c.setBackgroundColor(new Color(0xB4, 0x23, 0x18));
            c.setHorizontalAlignment(Element.ALIGN_CENTER);
            c.setPadding(8);
            banner.addCell(c);
            pdf.add(banner);
        }
        pdf.add(new Paragraph("Credit report", TITLE));
        PdfPTable who = table(2, 5);
        row(who, "Name", d.fullName());
        row(who, "Date of birth", date(d.dateOfBirth()));
        row(who, "PAN", d.maskedPan());
        row(who, "Fetched on", date(d.request().fetchedAt()));
        row(who, "Bureau reference", d.reference() == null ? "-" : d.reference());
        row(who, "Credit score", r.score() == null ? "No score (not enough credit history)" : r.score() + " (range 300 to 900)");
        if (!r.alerts().isEmpty()) row(who, "Alerts", String.join(", ", r.alerts().stream().map(SelfReportPdf::words).toList()));
        pdf.add(who);

        heading(pdf, "Loans and cards");
        if (r.accounts().isEmpty()) pdf.add(new Paragraph("None reported.", BODY));
        else {
            PdfPTable t = table(3, 3, 2, 2, 2, 2, 3);
            header(t, "Lender type", "Product", "Opened", "Sanctioned (INR)", "Balance (INR)", "Overdue (INR)", "Payment record");
            for (BureauReport.Account a : r.accounts()) {
                text(t, words(a.lenderType()));
                text(t, words(a.productType()) + (a.open() ? "" : " (closed)"));
                text(t, date(a.opened()));
                number(t, a.sanctioned());
                number(t, a.currentBalance());
                number(t, a.overdue());
                text(t, paymentRecord(a.dpd36()));
            }
            pdf.add(t);
        }

        heading(pdf, "Who checked your credit");
        if (r.enquiries().isEmpty()) pdf.add(new Paragraph("No enquiries reported.", BODY));
        else {
            PdfPTable t = table(2, 3, 3, 2);
            header(t, "Date", "Lender type", "Purpose", "Amount (INR)");
            for (BureauReport.Enquiry e : r.enquiries()) {
                text(t, date(e.date()));
                text(t, words(e.lenderType()));
                text(t, words(e.purpose()));
                number(t, e.amount());
            }
            pdf.add(t);
        }
        Paragraph foot = new Paragraph("Issued to the person named above, at their own request. This copy is yours. The copy we hold is "
                + "deleted on " + date(d.request().expiresAt()) + ", or as soon as you delete it.", BODY);
        foot.setSpacingBefore(18);
        pdf.add(foot);
        pdf.close();
        return out.toByteArray();
    }

    /** dpd36 is days past due per month, most recent first. */
    static String paymentRecord(List<Integer> dpd) {
        if (dpd.isEmpty()) return "Not reported";
        long late = dpd.stream().filter(n -> n != null && n > 0).count();
        if (late == 0) return "No late months in " + dpd.size();
        int worst = dpd.stream().filter(n -> n != null).mapToInt(Integer::intValue).max().orElse(0);
        return late + " late of " + dpd.size() + " months, worst " + worst + " days";
    }

    /** Lakh and crore grouping (12,34,567), which java.text cannot do. */
    static String indian(BigDecimal n) {
        String s = n.setScale(0, RoundingMode.HALF_UP).toPlainString();
        return s.replaceAll("(?<=\\d)(?=(\\d\\d)*\\d{3}$)", ",");
    }

    private static void heading(Document pdf, String text) {
        Paragraph p = new Paragraph(text, HEADING);
        p.setSpacingBefore(16);
        p.setSpacingAfter(4);
        pdf.add(p);
    }

    private static PdfPTable table(float... widths) {
        PdfPTable t = new PdfPTable(widths);
        t.setWidthPercentage(100);
        t.setSpacingBefore(8);
        return t;
    }

    private static void row(PdfPTable t, String label, String value) {
        for (Phrase p : List.of(new Phrase(label, BOLD), new Phrase(value, BODY))) {
            PdfPCell c = new PdfPCell(p);
            c.setBorder(PdfPCell.BOTTOM);
            c.setBorderColor(Color.LIGHT_GRAY);
            c.setPadding(5);
            t.addCell(c);
        }
    }

    private static void header(PdfPTable t, String... labels) {
        for (String l : labels) {
            PdfPCell c = new PdfPCell(new Phrase(l, BOLD));
            c.setBackgroundColor(new Color(0xEE, 0xF1, 0xF5));
            c.setPadding(4);
            t.addCell(c);
        }
        t.setHeaderRows(1);
    }

    private static void text(PdfPTable t, String s) {
        cell(t, s, Element.ALIGN_LEFT);
    }

    private static void number(PdfPTable t, BigDecimal n) {
        cell(t, n == null ? "-" : indian(n), Element.ALIGN_RIGHT);
    }

    private static void cell(PdfPTable t, String s, int align) {
        PdfPCell c = new PdfPCell(new Phrase(s, BODY));
        c.setPadding(4);
        c.setHorizontalAlignment(align);
        t.addCell(c);
    }

    private static String words(String code) {
        if (code == null) return "-";
        String s = code.replace('_', ' ').toLowerCase(Locale.ROOT).replace("psu", "PSU").replace("nbfc", "NBFC");
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String date(LocalDate d) {
        return d == null ? "-" : DATE.format(d);
    }

    private static String date(Instant i) {
        return i == null ? "-" : DATE.format(i.atZone(INDIA));
    }
}
