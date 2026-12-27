package com.cvp.app.selfreport;

import com.cvp.core.crypto.Hashing;
import java.nio.charset.StandardCharsets;

/** [DRAFT] Consent wording. Needs the bureau's and a lawyer's approval before real use; bump VERSION on any change. */
public final class SelfReportNotice {
    public static final String VERSION = "SELF-REPORT-DRAFT-1";
    public static final String TEXT = """
            I am asking for my own credit report. I appoint the operator of this service as my authorised \
            representative to request it from the credit bureau and show it to me. The report will be used only to \
            show it to me and let me download it. It will not be shared with any bank, lender or other person. It \
            will be stored in India and deleted after six months, or sooner if I withdraw this consent, which I can \
            do at any time by pressing Delete.""";
    public static final String SHA256 = Hashing.sha256Hex(TEXT.getBytes(StandardCharsets.UTF_8));

    private SelfReportNotice() {}
}
