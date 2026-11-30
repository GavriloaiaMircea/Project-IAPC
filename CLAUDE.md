# Context for Claude

IAPC course project (master's), solo team. Epic 1 (RAG).
Epic 1 deadline: **December 7, 2026**. Grading: 1 point per task; each task is presented to the
lab instructor (product owner) in short weekly progress meetings.

## Scope: Task 1 of every story

As a one-person team the user does the first task of each of the four stories (official list and
criteria: "tasks for first epic" PDF). Together they form one path: ingest local PDFs and web
sources, search with safe filters, rerank the results.

- **S1T1 PDF ingestion** (done, PR #1 merged): parse, structure-aware chunking with overlap, embed,
  store with metadata (`doc_id`, `version`, `source`, `page`, `chunk_index`, `checksum`) and stable `doc_id`.
- **S2T1 Internet ingestion** (done, PR #2 merged): a web page, a remote PDF and one third-party repository's docs are
  ingested; boilerplate (navigation, footers, cookie banners) removed; source URL and fetch date in
  metadata; one failed source is logged and does not stop the rest of the batch.
- **S3T1 Safe metadata filtering** (done, PR #3 merged): URL parameters parsed into a validated filter object, raw strings
  never reach the vector DB; only whitelisted fields and operators; invalid filter returns 400
  listing the valid fields; AND/OR filters work, demonstrated by a committed Postman collection;
  a null filter falls through to the standard flow.
- **S4T1 Reranker** (implemented in `retrieval-post`, PR not merged yet): retrieve a wider top-N (e.g. 20), rerank down to top-k (e.g. 5) with a
  cross-encoder; a golden set shows measured MRR or recall@k improvement vs. no reranking; model
  version pinned and added latency documented; if the reranker fails, the original order is kept.

Baseline for every task: tests for a success and a failure path, no secrets in the repo,
configuration documented, errors and key events logged, README updated, merged to `main` via PR.

## Decisions already made

- Embeddings: Ollama in Docker (`nomic-embed-text`, 768 dims), no API key.
- pgvector container on host port **5433** (5432 may be taken by a local PostgreSQL).
- Spring Boot 4.0.10, Spring AI 2.0.1, Spring Cloud 2025.1.5, Java 21, PDFBox 3.0.7.
- `doc_id` comes from the file name; same name + different content returns 409 (update is S1T2,
  not in scope).
- Chunks never cross page boundaries (exact page metadata).
- Search filters (S3T1): `GET /search?q=..&k=..&filter=<field>:<op>:<value>&match=all|any` on
  port 8083; whitelist in `FilterField`, expression built with `FilterExpressionBuilder`, never the
  text parser. `retrieval-pre` only reads `vector_store` (`initialize-schema: false`).
- Search query and relevance (S3T1): `QueryValidator` normalizes `q` and rejects non-questions with
  simple deterministic rules (no ML); `app.search.min-score` = 0.5 was measured (relevant top-1
  0.558-0.795, irrelevant 0.396-0.473, table in README). S4T1 must call with `minScore=0` for a full top-20.
  Acronyms in `app.search.short-terms` (AI, ML, HR, IT, ...) pass the 3-letter rule.
- Reranker (S4T1): `retrieval-post` (port 8084) calls `retrieval-pre` over HTTP (`RestClient`,
  `k=N&minScore=0`, filter/match passed on, its 400 problem returned unchanged, 503 when it is
  down), then `POST /rerank` on text-embeddings-inference (`reranker` service in compose, image
  `cpu-1.9.4`, port 8090, model and HF revision pinned). Default `BAAI/bge-reranker-base` with
  N=10, k=5, timeout 5 s: chosen on the golden set (MRR@5 0.681 -> 0.715, recall@5 0.867 -> 0.933,
  ~0.9 s). `bge-reranker-v2-m3` is much better (MRR@5 0.900) but 6-16 s on CPU; N=20 with base
  lowers MRR. Reranker failure -> 200, original order, `reranked:false` + `rerankError`, WARN.
- Golden set: `retrieval-post/src/main/resources/eval/golden-set.json`, 30 English questions,
  relevance by `source` + phrase in `content` (never `chunk_index`); written before measuring and
  not tuned. Evaluated by `POST /eval?n=..` (MRR@3/5, recall@3/5 as hit rate, p50/p95);
  raw reports in `retrieval-post/eval-results/`. Python is not installed: Java only (node for quick
  JSON checks).
- Module names follow the reference architecture: `ingest-static` (S1), `ingest-dynamic` (S2),
  `retrieval-pre` (S3), `retrieval-post` (S4). `eureka-server` and `api-gateway` are optional extras.

## Working rules

- **Never run `git commit` or `git push`.** The user commits. Propose small commits
  (several per task) with short messages and **no Co-Authored-By or other attribution lines**.
  The user uses Git Bash, so give bash syntax (`m=path`, not `$m = "path"`).
- Start every message with the current task tag: **[Setup]**, **[S1T1]**, **[S2T1]**, **[S3T1]**,
  **[S4T1]**, and say explicitly when a task starts and when it is finished.
- The user writes in Romanian; answer in Romanian.
- Test everything that can be tested: unit tests (`./mvnw test`) and an end-to-end run with
  Docker (see README).
