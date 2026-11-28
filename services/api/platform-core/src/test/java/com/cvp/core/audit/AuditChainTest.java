package com.cvp.core.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuditChainTest {

    private static List<AuditChain.Link> chain(int n) {
        List<AuditChain.Link> links = new ArrayList<>();
        String prev = AuditChain.GENESIS;
        for (long i = 1; i <= n; i++) {
            Map<String, Object> ev = Map.of("seq", i, "action", "A" + i);
            String h = AuditChain.hash(prev, ev);
            links.add(new AuditChain.Link(i, prev, h, ev));
            prev = h;
        }
        return links;
    }

    @Test
    void intactChainVerifies() {
        assertThat(AuditChain.firstBreak(chain(5))).isEmpty();
    }

    @Test
    void editedEventDetected() {
        var links = chain(5);
        var l = links.get(2);
        links.set(2, new AuditChain.Link(l.seq(), l.prevHash(), l.hash(), Map.of("seq", 3L, "action", "EDITED")));
        assertThat(AuditChain.firstBreak(links)).contains(3L);
    }

    @Test
    void deletedEventDetected() {
        var links = chain(5);
        links.remove(1);
        assertThat(AuditChain.firstBreak(links)).contains(3L);
    }

    @Test
    void canonicalJsonIgnoresKeyOrder() {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("b", 1);
        a.put("a", List.of("x", true));
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("a", List.of("x", true));
        b.put("b", 1);
        assertThat(CanonicalJson.write(a)).isEqualTo(CanonicalJson.write(b)).isEqualTo("{\"a\":[\"x\",true],\"b\":1}");
        assertThat(CanonicalJson.write(Map.of("d", new BigDecimal("1.50")))).isEqualTo("{\"d\":1.5}");
        assertThat(CanonicalJson.write("q\"\n")).isEqualTo("\"q\\\"\\n\"");
    }
}
