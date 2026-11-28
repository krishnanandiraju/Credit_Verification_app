# ADR-0003: Kubernetes runtime, managed service later

Status: **Accepted** (2026-11-28). Plain Kubernetes + Helm; managed Kubernetes decided with ADR-0002.

Now: container image (`services/api/Dockerfile`) and local docker-compose (`deploy/local/`). Helm chart to follow; it must run unchanged on a bank's own cluster.
