# ADR-0003: Kubernetes runtime, managed service later

Status: **Accepted** (2026-11-28). Plain Kubernetes + Helm; managed Kubernetes decided with ADR-0002.

Built: container image (`services/api/Dockerfile`), local docker-compose (`deploy/local/`), Helm chart `deploy/helm/cvp-api` (lint passes; not yet installed on a cluster). It uses only core Kubernetes APIs so it runs unchanged on a bank's own cluster.
