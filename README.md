# EduPulse AI – RAG Ingestion

IAPC course project, Epic 1 (RAG). As a one-person team the project covers **Task 1 of every
story**; together they form one path: ingest local PDFs and web sources, search with safe
filters, rerank the results.

## Scope

| Task | Description | Module | Status |
|------|-------------|--------|--------|
| S1T1 | PDF ingestion: parse, structure-aware chunking with overlap, embed, store with metadata and a stable `doc_id` | `ingest-static` | done |
| S2T1 | Internet ingestion: web pages, remote PDFs and repository docs, boilerplate removed, source URL and fetch date in metadata, failed sources do not stop a batch | `ingest-dynamic` | done |
| S3T1 | Safe metadata filtering: validated filter object, whitelisted fields and operators, AND/OR | `retrieval-pre` | todo |
| S4T1 | Reranker: wider top-N reranked to top-k with a cross-encoder, measured on a golden set | `retrieval-post` | todo |

## Architecture

- `ingest-common`: library shared by the ingestion services: structure-aware chunker, PDF parser,
  `doc_id`/checksum/chunk ids, metadata keys and the read-only chunk repository
- `ingest-static`: PDF upload and folder ingestion service (port 8081)
- `ingest-dynamic`: internet ingestion service (port 8082)
- PostgreSQL + pgvector: vectors and metadata (table `vector_store`, HNSW index, cosine distance),
  shared by both ingestion services
- Ollama: local embedding model, called through Spring AI
- Planned: `eureka-server` (service registry) and `api-gateway` (single public entry point, port 8080)

## Stack

Java 21, Spring Boot 4.0, Spring AI 2.0, PostgreSQL 17 with pgvector, Ollama, PDFBox, jsoup,
Docker Compose.

## Running locally

Requirements: JDK 21 and Docker Desktop. Maven is not needed, the wrapper (`mvnw`) downloads it.

1. Copy `.env.example` to `.env` and set `POSTGRES_PASSWORD`.
2. Start the database and the embedding model:
   ```
   docker compose up -d
   ```
3. Start a service (the first start downloads the embedding model, about 270 MB). `-am` also
   builds `ingest-common`, which both services depend on:
   ```
   ./mvnw -pl ingest-static -am spring-boot:run
   ./mvnw -pl ingest-dynamic -am spring-boot:run
   ```
   The two services can run at the same time, each in its own terminal.
4. Check they are up: `curl localhost:8081/actuator/health` and `curl localhost:8082/actuator/health`

## Configuration

All settings are environment variables, read from `.env` (never committed). No API keys are
needed: embeddings run locally and public GitHub READMEs are read without a token.

| Variable | Default | Used by | Meaning |
|----------|---------|---------|---------|
| `POSTGRES_PASSWORD` | – (required) | both | Database password |
| `POSTGRES_DB`, `POSTGRES_USER` | `edupulse` | both | Database name and user |
| `DB_PORT` | `5433` | both | Host port of the pgvector container (5433 avoids a locally installed PostgreSQL) |
| `EMBEDDING_MODEL` | `nomic-embed-text` | both | Ollama embedding model, pulled automatically if missing |
| `EMBEDDING_DIMENSIONS` | `768` | both | Must match the model; changing the model means re-indexing |
| `APP_CHUNK_SIZE` | `1000` | both | Maximum chunk length, in characters |
| `APP_CHUNK_OVERLAP` | `150` | both | Characters repeated from the end of the previous chunk |
| `APP_RESOURCES_DIR` | `../resources` | static | Folder ingested by `POST /ingest/resources` |
| `APP_FETCH_CONNECT_TIMEOUT` | `5s` | dynamic | Time allowed to open a connection to a source |
| `APP_FETCH_TIMEOUT` | `30s` | dynamic | Time allowed for a whole download (headers and body) |
| `APP_FETCH_MAX_SIZE` | `20MB` | dynamic | Larger responses are rejected while downloading |
| `APP_FETCH_USER_AGENT` | `EduPulseIngest/0.1 (IAPC course project)` | dynamic | User-Agent sent to every source (some sites, e.g. Wikipedia, block anonymous clients) |
| `APP_GITHUB_API_URL` | `https://api.github.com` | dynamic | GitHub REST API used to read repository READMEs |

## S1T1: PDF ingestion

### How it works

1. **Parse** (`PdfParser`): PDFBox extracts the text page by page, in content-stream order, so
   the columns of a two-column page are read one after the other instead of line by line.
2. **Chunk** (`StructureAwareChunker`): paragraphs are kept whole when they fit; long paragraphs
   are split at sentence boundaries, then between words. Consecutive chunks overlap by up to
   `APP_CHUNK_OVERLAP` characters, cut at a word boundary. Chunks never cross pages, so every
   chunk has an exact page number. Words hyphenated across lines are joined again.
3. **Embed and store** (`PdfIngestionService`): chunks are embedded by Spring AI and stored in
   pgvector with this metadata:

   | Key | Example | Meaning |
   |-----|---------|---------|
   | `doc_id` | `doc-de603175208b06a9` | Stable id derived from the file name (same name, same id) |
   | `version` | `1` | Document version |
   | `source` | `data-protection-policy.pdf` | File name |
   | `page` | `2` | 1-based page number |
   | `chunk_index` | `0` | Position of the chunk in the document |
   | `checksum` | `db3b05ab…` | SHA-256 of the file content |

4. **No duplicates**: if a file with the same name and checksum is already stored, it is skipped.
   Chunk ids are derived from `doc_id`, version and chunk index, so even a forced re-run would
   overwrite the same rows. The same name with different content returns `409 Conflict`
   (replacing a document is the update process, S1T2, out of scope).

### API

| Method | Path | Result |
|--------|------|--------|
| `POST` | `/ingest` (multipart field `file`) | `201` ingested, `200` already ingested and unchanged, `400` not a valid PDF or no text, `409` same name with different content |
| `POST` | `/ingest/resources` | Ingests every PDF in the resources folder; a failed file is reported as `FAILED` and does not stop the others |

```
curl -F "file=@resources/data-protection-policy.pdf" localhost:8081/ingest
curl -X POST localhost:8081/ingest/resources
```

### Sample PDFs

`resources/` contains three generated samples: a two-page policy, a table
(`retention-schedule-table.pdf`) and a two-column report (`audit-report-two-columns.pdf`).
To regenerate them:

```
./mvnw -q -pl ingest-static -am test-compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt -Dmdep.includeScope=test
java -cp "ingest-static/target/test-classes;$(cat ingest-static/target/cp.txt)" com.edupulse.ingeststatic.support.SamplePdfGenerator resources
```

(On Linux or macOS use `:` instead of `;` in the classpath.)

### Manual chunk check

Prints 20 random chunks with their metadata, to check that no text is broken or garbled:

```
docker exec edupulse-pgvector psql -U edupulse -d edupulse -c "SELECT metadata->>'source' AS source, metadata->>'page' AS page, content FROM vector_store ORDER BY random() LIMIT 20"
```

With the default chunk size the three samples give 5 chunks. To get more (22 with these samples),
delete the PDF chunks, restart the service with `APP_CHUNK_SIZE=300` and `APP_CHUNK_OVERLAP=60`, and
ingest again (unchanged files are otherwise skipped):

```
docker exec edupulse-pgvector psql -U edupulse -d edupulse -c "DELETE FROM vector_store WHERE metadata->>'source_url' IS NULL"
```

## S2T1: Internet ingestion

`ingest-dynamic` ingests internet sources into the same `vector_store` table as `ingest-static`,
reusing its chunker, PDF parser, identifiers and metadata schema from `ingest-common`.

### How it works

1. **Validate** (`SourceUrl`): only absolute `http`/`https` URLs with a host; URLs with
   credentials are refused (and masked as `***@` in logs and batch results). The URL is
   normalized (lower-case scheme and host, default port and `#fragment` dropped, `./..`
   resolved) so the same page always gets the same `doc_id`.
2. **Resolve** (`RepositoryDocsResolver`): a GitHub repository URL
   (`https://github.com/{owner}/{repo}`) is read through the GitHub REST API
   (`/repos/{owner}/{repo}/readme`, raw Markdown) instead of the script-heavy repository page.
   Any other URL is fetched as it is.
3. **Fetch** (`WebFetcher`): Java `HttpClient` with a connect timeout, a timeout for the whole
   download and a size limit enforced while streaming. Redirects are followed, but never from
   https to http. A non-2xx status, timeout, DNS or connection error becomes a short error message.
4. **Extract** (`ContentExtractor`): the format is taken from `Content-Type`, the URL extension
   or the first bytes (`%PDF-`, `<html`):
   - **PDF** → `PdfParser` from `ingest-common`, page by page (exact `page` metadata).
   - **HTML** → `HtmlTextExtractor` (jsoup) keeps the main text and removes boilerplate:
     cookie/consent banners (consent tools such as OneTrust or Cookiebot, elements named
     `cookie-banner`/`consent-notice`…, and short blocks about cookies with an
     Accept/Reject/Got it control), scripts and styles, `nav`, `aside`, form controls, ARIA
     navigation/banner/contentinfo/search landmarks, hidden elements, elements named like
     `navbar`, `menu`, `sidebar`, `breadcrumbs`, `footer`, `toc`, `toolbar`, `share`, `ads`,
     the page `header` and every `footer`, and blocks that are mostly links (menus without
     semantic markup). The content is taken from `main`, `[role=main]` or a single `article`,
     otherwise `body`. Headings, paragraphs, list items and table rows keep their line breaks so
     the chunker can split on them. A paragraph that merely mentions cookies is kept.
   - **Markdown** (README, `.md`) → `MarkdownTextCleaner` drops badges, images, HTML tags and
     comments, link targets and table rules, and keeps the text and fenced code unchanged.
5. **Deduplicate**: the checksum is the SHA-256 of the raw bytes for PDFs and of the extracted
   text for web pages and Markdown, so markup that changes on every request (tokens, ads) does
   not make an unchanged page look new. Same URL + same checksum → `SKIPPED`, nothing stored.
   Same URL with different content → `409 Conflict` (versioning is S2T2, out of scope).
6. **Chunk, embed and store**: the shared chunker and `ChunkDocuments` from `ingest-common`.
   Every chunk has the S1T1 metadata plus the source URL and fetch date:

   | Key | Example | Meaning |
   |-----|---------|---------|
   | `doc_id` | `doc-fc8d32f196e0f0c2` | Stable id derived from the normalized URL |
   | `version` | `1` | Document version |
   | `source` | `arxiv.org/pdf/2005.11401` | Host and path, short and readable |
   | `page` | `9` | 1-based PDF page; always `1` for web pages and Markdown |
   | `chunk_index` | `50` | Position of the chunk in the document |
   | `checksum` | `23e3249e…` | SHA-256 of the PDF bytes or of the extracted text |
   | `source_url` | `https://arxiv.org/pdf/2005.11401` | Normalized URL the document was ingested from |
   | `fetched_at` | `2026-11-30T09:07:09Z` | Download time, ISO-8601 UTC |

7. **Batch**: URLs are processed in order; a source that fails is logged at `ERROR` with the
   reason, reported as `FAILED` and the rest of the batch continues. A summary line
   (`Batch finished: 5 sources, 4 ingested, 0 skipped, 1 failed`) is logged at the end.

Out of scope for S2T1: versioning of changed sources (S2T2), scheduled re-ingestion (S2T3) and
the full SSRF protection with an allowlist and private address checks (S2T4). Pages that build
their content with JavaScript are read as served; scripts are not executed.

### API

Both endpoints take JSON and return the same result objects as `ingest-static`.

| Method | Path | Body | Result |
|--------|------|------|--------|
| `POST` | `/ingest/url` | `{"url": "https://..."}` | `201` ingested, `200` already ingested and unchanged, `400` invalid URL or body, `409` same URL with different content, `422` unsupported content or no readable text, `502` the source could not be fetched (HTTP error, timeout, DNS, too large) |
| `POST` | `/ingest/urls` | `{"urls": ["https://...", ...]}` (1 to 50) | `200` with one result per URL: `INGESTED`, `SKIPPED` or `FAILED` with the reason; `400` for an empty or too large list |

Errors use RFC 9457 problem details (`title`, `detail`, `status`).

### Example

`ingest-dynamic/web-sources.json` lists a web page with a cookie banner, navigation and footer
(GOV.UK), a Wikipedia article, a remote PDF (the RAG paper on arXiv), a third-party repository
(pgvector on GitHub) and a URL that cannot be resolved, to show a failure inside a batch:

```
curl -H "Content-Type: application/json" -d @ingest-dynamic/web-sources.json localhost:8082/ingest/urls
```

Result of the end-to-end run (shortened):

```
[{"docId":"doc-adc3179defd693fe","source":"https://www.gov.uk/data-protection","status":"INGESTED","chunkCount":4,"message":"Ingested HTML with 1 page(s)"},
 {"docId":"doc-b43f8e16786a1aa9","source":"https://en.wikipedia.org/wiki/Retrieval-augmented_generation","status":"INGESTED","chunkCount":27,"message":"Ingested HTML with 1 page(s)"},
 {"docId":"doc-fc8d32f196e0f0c2","source":"https://arxiv.org/pdf/2005.11401","status":"INGESTED","chunkCount":104,"message":"Ingested PDF with 19 page(s)"},
 {"docId":"doc-c5f2c6c39c63757b","source":"https://github.com/pgvector/pgvector","status":"INGESTED","chunkCount":44,"message":"Ingested MARKDOWN with 1 page(s)"},
 {"docId":"doc-ebe51899ba161a0c","source":"https://does-not-exist.invalid/privacy-guide","status":"FAILED","chunkCount":0,"message":"Could not connect to does-not-exist.invalid (UnresolvedAddressException)"}]
```

Running the same batch again returns `SKIPPED` for the four sources and the row count of
`vector_store` does not change. A single URL:

```
curl -H "Content-Type: application/json" -d '{"url": "https://www.gov.uk/data-protection"}' localhost:8082/ingest/url
```

### Checking the stored chunks

Chunks per web source, with URL and fetch date:

```
docker exec edupulse-pgvector psql -U edupulse -d edupulse -c "SELECT metadata->>'source' AS source, metadata->>'source_url' AS source_url, metadata->>'fetched_at' AS fetched_at, count(*) AS chunks FROM vector_store WHERE metadata->>'source_url' IS NOT NULL GROUP BY 1, 2, 3"
```

Boilerplate check: should print `0` (the phrase is in the raw GOV.UK page, in its cookie banner):

```
docker exec edupulse-pgvector psql -U edupulse -d edupulse -c "SELECT count(*) FROM vector_store WHERE content ILIKE '%Accept additional cookies%'"
```

## Tests

```
./mvnw test
```

Runs the tests of all modules (99 tests). They need neither Docker, Ollama nor internet access:
`ingest-dynamic` tests serve their HTML pages, PDFs and a fake GitHub API from a local HTTP
server on `127.0.0.1`, and mock the vector store.

| Module | What is tested |
|--------|----------------|
| `ingest-common` | chunker, PDF parser, identifiers (file and URL `doc_id`), chunk metadata |
| `ingest-static` | PDF ingestion service (incl. folder batch with a broken file) and REST controller |
| `ingest-dynamic` | URL validation, fetching (redirect, 404, timeout, size limit, connection refused), format detection, HTML boilerplate removal, Markdown cleaning, GitHub README resolution, ingestion service (web page, remote PDF, README, skip unchanged, conflict, batch with failures), REST controller (201/200/400/409/422/502) |

A single module: `./mvnw -pl ingest-dynamic -am test`.
