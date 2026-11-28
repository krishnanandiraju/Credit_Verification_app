package com.cvp.core.audit;

import com.cvp.core.crypto.Hashing;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Per-tenant hash chain: hash_n = SHA-256(prev_hash || canonical_json(event_n)).
 * The genesis prev_hash is 64 zeros.
 */
public final class AuditChain {
    public static final String GENESIS = "0".repeat(64);

    private AuditChain() {}

    public static String hash(String prevHash, Map<String, Object> canonicalEvent) {
        return Hashing.sha256Hex(prevHash + CanonicalJson.write(canonicalEvent));
    }

    public record Link(long seq, String prevHash, String hash, Map<String, Object> event) {}

    /** Returns the seq of the first broken link, or empty if the chain is intact. */
    public static Optional<Long> firstBreak(List<Link> links) {
        String expectedPrev = GENESIS;
        long expectedSeq = 1;
        for (Link l : links) {
            if (l.seq() != expectedSeq || !l.prevHash().equals(expectedPrev) || !hash(l.prevHash(), l.event()).equals(l.hash())) {
                return Optional.of(l.seq());
            }
            expectedPrev = l.hash();
            expectedSeq++;
        }
        return Optional.empty();
    }
}
