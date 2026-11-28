package com.cvp.core.port;

import java.util.List;

/** DLT rules: only pre-registered template ids, sender header per bank. */
public record SmsRequest(String dltTemplateId, String senderHeader, String mobile, List<String> variables) {
    public SmsRequest {
        variables = List.copyOf(variables);
    }
}
