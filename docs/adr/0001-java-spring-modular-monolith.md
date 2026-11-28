# ADR-0001: Java 21 + Spring Boot modular monolith

Status: **Accepted** (2026-11-28, confirmed by product owner)

Context: regulated domain, small team, vendor SDKs (XML-DSig, PKCS#11, ECDH for AA) are strongest on the JVM; bank IS auditors know Java.

Decision: one deployable (`services/api/app`), pure-Java `platform-core` (ports, crypto, consent gate, audit chain, no Spring), one Gradle sub-project per adapter.

Consequences: adapters compile and test in isolation; module boundaries need enforcing (ArchUnit/Spring Modulith, not added yet).
