# EduPulse AI – RAG Ingestion and Retrieval

IAPC course project, Epic 1 (RAG). As a one-person team the project covers **Task 1 of every
story**; together they form one path: ingest local PDFs and web sources, search with safe
filters, rerank the results.

## Scope

| Task | Description | Module | Status |
|------|-------------|--------|--------|
| S1T1 | PDF ingestion: parse, structure-aware chunking with overlap, embed, store with metadata and a stable `doc_id` | `ingest-static` | done |
| S2T1 | Internet ingestion: web pages, remote PDFs and repository docs, boilerplate removed, source URL and fetch date in metadata, failed sources do not stop a batch | `ingest-dynamic` | done |
| S3T1 | Safe metadata filtering: URL parameters parsed into a validated filter object, whitelisted fields and operators, 400 with the valid fields, AND/OR, Postman collection | `retrieval-pre` | done |
| S4T1 | Reranker: wider top-N reranked to top-k with a cross-encoder, measured on a golden set, pinned model, original order kept when the reranker fails | `retrieval-post` | done |

## Architecture

- `ingest-common`: library shared by the ingestion services: structure-aware chunker, PDF parser,
  `doc_id`/checksum/chunk ids, metadata keys and the read-only chunk repository
- `ingest-static`: PDF upload and folder ingestion service (port 8081)
- `ingest-dynamic`: internet ingestion service (port 8082)
- `retrieval-pre`: semantic search with safe metadata filters (port 8083); reads the vector store,
  never changes it
- `retrieval-post`: reranked search (port 8084); takes the top-N from `retrieval-pre` over HTTP and
  reorders it with a cross-encoder down to top-k
- PostgreSQL + pgvector: vectors and metadata (table `vector_store`, HNSW index, cosine distance),
  shared by all services; the table is created by `ingest-static`
- Ollama: local embedding model, called through Spring AI
- Reranker: Hugging Face text-embeddings-inference (CPU) serving a BGE cross-encoder (port 8090)
- Planned: `eureka-server` (service registry) and `api-gateway` (single public entry point, port 8080)

## Stack

Java 21, Spring Boot 4.0, Spring AI 2.0, PostgreSQL 17 with pgvector, Ollama, PDFBox, jsoup,
text-embeddings-inference (BGE reranker), Docker Compose.

## Running locally

Requirements: JDK 21 and Docker Desktop. Maven is not needed, the wrapper (`mvnw`) downloads it.

1. Copy `.env.example` to `.env` and set `POSTGRES_PASSWORD`.
2. Start the database, the embedding model and the reranker (the reranker downloads its model,
   about 1.1 GB, on the first start):
   ```
   docker compose up -d
   ```
3. Start a service (the first start downloads the embedding model, about 270 MB). `-am` also
   builds `ingest-common`, which the ingestion and search services depend on:
   ```
   ./mvnw -pl ingest-static -am spring-boot:run
   ./mvnw -pl ingest-dynamic -am spring-boot:run
   ./mvnw -pl retrieval-pre -am spring-boot:run
   ./mvnw -pl retrieval-post -am spring-boot:run
   ```
   The services can run at the same time, each in its own terminal. Start `ingest-static` at
   least once before `retrieval-pre`: it creates the `vector_store` table. `retrieval-post`
   needs `retrieval-pre` (and the reranker) running.
4. Check they are up: `curl localhost:8081/actuator/health` (8082, 8083, 8084 for the others)

## Configuration

All settings are environment variables, read from `.env` (never committed). No API keys are
needed: embeddings run locally and public GitHub READMEs are read without a token.

| Variable | Default | Used by | Meaning |
|----------|---------|---------|---------|
| `POSTGRES_PASSWORD` | – (required) | all | Database password |
| `POSTGRES_DB`, `POSTGRES_USER` | `edupulse` | all | Database name and user |
| `DB_PORT` | `5433` | all | Host port of the pgvector container (5433 avoids a locally installed PostgreSQL) |
| `EMBEDDING_MODEL` | `nomic-embed-text` | all | Ollama embedding model, pulled automatically if missing; search must use the model the chunks were ingested with |
| `EMBEDDING_DIMENSIONS` | `768` | all | Must match the model; changing the model means re-indexing |
| `APP_CHUNK_SIZE` | `1000` | static, dynamic | Maximum chunk length, in characters |
| `APP_CHUNK_OVERLAP` | `150` | static, dynamic | Characters repeated from the end of the previous chunk |
| `APP_RESOURCES_DIR` | `../resources` | static | Folder ingested by `POST /ingest/resources` |
| `APP_FETCH_CONNECT_TIMEOUT` | `5s` | dynamic | Time allowed to open a connection to a source |
| `APP_FETCH_TIMEOUT` | `30s` | dynamic | Time allowed for a whole download (headers and body) |
| `APP_FETCH_MAX_SIZE` | `20MB` | dynamic | Larger responses are rejected while downloading |
| `APP_FETCH_USER_AGENT` | `EduPulseIngest/0.1 (IAPC course project)` | dynamic | User-Agent sent to every source (some sites, e.g. Wikipedia, block anonymous clients) |
| `APP_GITHUB_API_URL` | `https://api.github.com` | dynamic | GitHub REST API used to read repository READMEs |
| `APP_SEARCH_DEFAULT_K` | `5` | retrieval | Chunks returned when `k` is not given |
| `APP_SEARCH_MAX_K` | `20` | retrieval | Largest accepted `k` |
| `APP_SEARCH_MAX_QUERY_LENGTH` | `1000` | retrieval | Longest accepted query text `q`, in characters |
| `APP_SEARCH_MIN_SCORE` | `0.5` | retrieval | Minimum similarity (0 to 1) of a returned chunk; `0` keeps every chunk. Measured, see S3T1 |
| `APP_SEARCH_MIN_QUERY_LETTERS` | `3` | retrieval | Letters a query needs after normalization |
| `RERANKER_MODEL` | `BAAI/bge-reranker-base` | compose, post | Cross-encoder served by the `reranker` container (also shown in responses) |
| `RERANKER_REVISION` | `2cfc18c9415c912f9d8155881c133215df768a70` | compose | Pinned Hugging Face commit of the model; change it together with `RERANKER_MODEL` |
| `RERANKER_PORT` | `8090` | compose | Host port of the reranker |
| `RERANKER_MAX_BATCH_TOKENS` | `16384` | compose | Tokens per batch in TEI; `4096` for `bge-reranker-v2-m3` on a Docker VM with 8 GB |
| `RETRIEVAL_PRE_URL` | `http://localhost:8083` | post | Where the candidates come from |
| `RERANKER_URL` | `http://localhost:8090` | post | text-embeddings-inference base URL |
| `APP_RERANK_DEFAULT_K` | `5` | post | Chunks returned when `k` is not given |
| `APP_RERANK_DEFAULT_N` | `10` | post | Candidates when `n` is not given (measured, see S4T1) |
| `APP_RERANK_MAX_N` | `20` | post | Largest `n`; must not exceed `APP_SEARCH_MAX_K` of retrieval-pre |
| `APP_RERANK_TIMEOUT` | `5s` | post | After this the reranker is given up and the original order is returned |
| `APP_RERANK_RETRIEVAL_TIMEOUT` | `30s` | post | Time allowed for retrieval-pre (it embeds the query) |
| `APP_RERANK_CONNECT_TIMEOUT` | `2s` | post | Time allowed to open a connection to either service |
| `APP_EVAL_GOLDEN_SET` | `classpath:eval/golden-set.json` | post | Golden set used by `POST /eval` (a `file:` path also works) |

The small-talk words that are rejected as a query on their own, and the acronyms accepted
although they are shorter than 3 letters, are lists in
`retrieval-pre/src/main/resources/application.yaml` (`app.search.small-talk`, `app.search.short-terms`).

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

## S3T1: Safe metadata filtering

`retrieval-pre` runs a semantic search over the chunks stored by both ingestion services and
can restrict it with metadata filters. It only reads `vector_store`
(`initialize-schema: false`; the startup line "Initializing PGVectorStore schema" is printed by
Spring AI anyway, but no DDL runs).

### How it works

Every parameter is checked before the query is embedded or the database is touched:

1. **Validate the query** (`QueryValidator`): the text is normalized and obvious non-questions
   are rejected with `400` (see [Query validation](#query-validation)).
2. **Parse and validate the filter** (`FilterParser`): the URL parameters become a
   `SearchFilter`, a list of typed conditions (`FieldCondition`: whitelisted field, operator,
   values as `String` or `Integer`) joined by AND or OR. Every problem is collected; if there is
   any, nothing is searched and the response is `400`.
3. **Build the expression** (`FilterExpressions`): the Spring AI `Filter.Expression` is built with
   `FilterExpressionBuilder` from the validated object. The text parser
   (`FilterExpressionTextParser`) is never used and no strings are concatenated; field names
   come from the whitelist enum, not from the request.
4. **Search** (`SearchService`): `SearchRequest` with the normalized query, `topK`, the
   expression and `similarityThreshold(minScore)`. A request without filter passes a `null`
   expression: the standard similarity search. Chunks below the threshold are cut, so an
   unrelated question returns `200` with `count: 0`.
5. **Log**: every search logs the normalized query, `k`, the threshold, the filter in its
   validated form, the result count and the top score; every rejected query or filter is
   logged at `WARN` with the reason (control characters removed, long values shortened, so a
   request cannot forge log lines).

**Why raw strings cannot reach the database.** pgvector (Spring AI 2.0.1,
`PgVectorFilterExpressionConverter`) turns the expression into a JSON path that is pasted into
the SQL text: `metadata::jsonb @@ '$."source" == "a.pdf" && $."page" >= 2'::jsonpath`. The
converter writes values as JSON (`"` and `\` escaped) and doubles `'`, which keeps a value inside
its literal (`FilterExpressionsTest` checks this with hostile values and with the widest URL the
whitelist accepts). That is the second line of defence. The first is the whitelist: only known
fields and operators, numbers parsed as integers, and strings restricted to a per-field
character set that never contains a quote (`"` or `'`), a backslash, whitespace other than a
plain space in `source`, or a control character, so such values are rejected with `400` before
any SQL is built.

### API

`GET /search?q=<text>&k=<1..20>&minScore=<0..1>&filter=<field>:<operator>:<value>&match=all|any`

| Parameter | Required | Meaning |
|-----------|----------|---------|
| `q` | yes | Search text (at most 1000 characters), normalized and validated |
| `k` | no, default `5` | Number of chunks, 1 to 20 |
| `minScore` | no, default `0.5` (`APP_SEARCH_MIN_SCORE`) | Minimum similarity, 0 to 1 with at most 4 decimals; `0` turns the threshold off |
| `filter` | no, repeatable (at most 10) | One condition: `<field>:<operator>:<value>`. Only the first two `:` separate the parts, so URLs work as values. For `in`, separate the values with `,` (at most 20) |
| `match` | no, default `all` | `all` joins the conditions with AND, `any` with OR |

Any other parameter (e.g. `source=a.pdf` instead of `filter=source:eq:a.pdf`) returns `400`
rather than being silently ignored.

Whitelisted fields and operators (names are case-sensitive):

| Field | Type | Operators | Accepted values |
|-------|------|-----------|-----------------|
| `doc_id` | string | `eq`, `ne`, `in` | `doc-` + 16 lower-case hex digits |
| `version` | number | `eq`, `ne`, `in`, `gt`, `gte`, `lt`, `lte` | whole number 0 to 999999999 |
| `source` | string | `eq`, `ne`, `in` | up to 200 letters (diacritics included), digits, spaces and `. _ ~ ( ) + % / : -` (`:` for `host:port`) |
| `page` | number | `eq`, `ne`, `in`, `gt`, `gte`, `lt`, `lte` | whole number 0 to 999999999 |
| `chunk_index` | number | `eq`, `ne`, `in`, `gt`, `gte`, `lt`, `lte` | whole number 0 to 999999999 |
| `checksum` | string | `eq`, `ne`, `in` | 64 lower-case hex digits |
| `source_url` | string | `eq`, `ne`, `in` | `http(s)://` URL, up to 500 characters of letters, digits and `. _ ~ : / ? = & % + ( ) ! * ; @ # , -`, e.g. `https://en.wikipedia.org/wiki/Python_(programming_language)` |

Limitation: in an `in` list the comma separates the values, so a `source_url` that contains a
comma is filtered with `eq` (several `eq` filters with `match=any` replace `in`). Quotes,
apostrophes, backslashes, spaces and control characters are never accepted in a URL.

Examples:

```
# no filter (standard search)
curl -G localhost:8083/search --data-urlencode "q=how long are invoices kept"
# one file
curl -G localhost:8083/search --data-urlencode "q=data protection" -d k=10 --data-urlencode "filter=source:eq:retention-schedule-table.pdf"
# AND: page 2 or later of the policy
curl -G localhost:8083/search --data-urlencode "q=data protection" -d k=10 --data-urlencode "filter=source:eq:data-protection-policy.pdf" --data-urlencode "filter=page:gte:2"
# OR: either of two files
curl -G localhost:8083/search --data-urlencode "q=audit findings and retention" -d k=10 --data-urlencode "filter=source:eq:retention-schedule-table.pdf" --data-urlencode "filter=source:eq:audit-report-two-columns.pdf" -d match=any
# in, and a numeric range
curl -G localhost:8083/search --data-urlencode "q=personal data" --data-urlencode "filter=source:in:data-protection-policy.pdf,audit-report-two-columns.pdf"
curl -G localhost:8083/search --data-urlencode "q=data protection" --data-urlencode "filter=page:gte:2" --data-urlencode "filter=page:lte:5"
# threshold off (every chunk, as the S4T1 reranker will need)
curl -G localhost:8083/search --data-urlencode "q=data protection" -d k=20 -d minScore=0
```

Response (`200`). `query` is the normalized text that was searched; `originalQuery` is only
present when normalization changed it. `filter` is the applied filter in its validated form,
`null` without filter. `source_url` is only present for internet sources:

```
{"query":"breach notification","originalQuery":"breach  breach breach notification","k":3,"minScore":0.5,"filter":null,"count":3,
 "results":[{"content":"...","score":0.652,"doc_id":"doc-de603175208b06a9","source":"data-protection-policy.pdf","page":2,"chunk_index":10}, ...]}
```

An invalid filter returns `400` as an RFC 9457 problem with every error, the whitelist and the
syntax:

```
{"title":"Invalid filter","status":400,
 "detail":"filter 'author:eq:smith': unknown field 'author'; allowed fields: doc_id, version, source, page, chunk_index, checksum, source_url",
 "errors":["filter 'author:eq:smith': unknown field 'author'; ..."],
 "allowedFields":[{"field":"doc_id","type":"string","operators":["eq","ne","in"],"format":"'doc-' followed by 16 lower-case hex digits"}, ...],
 "allowedMatch":["all","any"],
 "syntax":"filter=<field>:<operator>:<value> (repeatable; for 'in' separate values with ','), match=all|any"}
```

Other errors: `400` "Invalid query" (below), `400` "Invalid request" for an invalid `k` or
`minScore`, `503` when the database or Ollama cannot be reached.

### Query validation

`QueryValidator` applies simple, deterministic rules (no gibberish heuristics, no model), in
this order. Rejected queries are never embedded and never reach the database.

**Normalization** (the normalized text is what gets searched): trim, collapse whitespace into one
space, drop a word equal to the one before it (ignoring case, diacritics and punctuation):
`"  breach   breach breach notification "` → `"breach notification"`.

| Rule | Rejected (`400`, title `Invalid query`) | Accepted | `detail` |
|------|-----------------------------------------|----------|----------|
| no letters | `???`, `12345`, `!!!` | `72 hours` | `The query contains no letters; ask a question in words` |
| one character repeated | `kkkkkk`, `aaaaaa` (more than half of the characters are in runs of 4+ equal characters) | `bookkeeping`, `Mississippi`, `hmmmm what is gdpr` | `The query is mostly one character repeated (like 'kkkkkk')` |
| one word repeated | `salut salut`, `a a a a` (after normalization one word is left and it is too short or small talk) | `breach breach breach` → searched as `breach` | `The query only repeats the word 'salut'` |
| too short | `ab`, `x?` (fewer than `APP_SEARCH_MIN_QUERY_LETTERS`, default 3 letters) | `GDPR`, `RAG?`, and the acronyms of `app.search.short-terms`: `AI`, `ai?`, `HR`, `AI ML` | `The query is too short: at least 3 letters are needed` |
| only small talk | `salut`, `Salut, ce faci?`, `Bună ziua!`, `Hi, how are you?`, `thanks` | `salut, cât timp se păstrează notele?`, `test results retention` | `The query is only a greeting or small talk; ask a question about the documents` |

The small-talk words and phrases are listed in `application.yaml` (`app.search.small-talk`,
Romanian and English: salut, buna, buna ziua, ce faci, multumesc, hello, hi, hey, how are you,
thanks, ok, test…). A query is rejected only when it consists **exclusively** of them; they are
matched ignoring case, diacritics and punctuation. An empty list turns this rule off.

### Relevance threshold

`app.search.min-score` (`APP_SEARCH_MIN_SCORE`, default **0.5**) is passed to
`SearchRequest.similarityThreshold(...)`. The score is the cosine similarity
(`1 - cosine distance`); pgvector only returns chunks above it. A request can override it with
`minScore` (0 to 1); `0` turns it off.

The default was measured, not guessed: each question was sent with `minScore=0&k=5` against
the 3 sample PDFs and the 5 web sources (217 chunks), recording the score of the best and of the
5th chunk:

| Group | Question | top-1 | top-5 | Best source |
|-------|----------|------:|------:|-------------|
| relevant | how long are exam results kept | 0.647 | 0.564 | retention-schedule-table.pdf |
| relevant | breach notification 72 hours | 0.753 | 0.591 | audit-report-two-columns.pdf |
| relevant | what is retrieval augmented generation | 0.794 | 0.674 | Wikipedia (RAG) |
| relevant | how to create an hnsw index in pgvector | 0.702 | 0.639 | github.com/pgvector/pgvector |
| relevant | how long are invoices kept | 0.558 | 0.473 | audit-report-two-columns.pdf |
| relevant | what did the audit find | 0.593 | 0.511 | audit-report-two-columns.pdf |
| relevant | who is the data protection officer | 0.795 | 0.674 | data-protection-policy.pdf |
| relevant | rights of individuals under data protection law | 0.778 | 0.690 | www.gov.uk/data-protection |
| relevant | how does RAG combine a retriever with a generator | 0.677 | 0.619 | arxiv.org/pdf/2005.11401 |
| relevant | how to use pgvector from java | 0.786 | 0.670 | pgvector-java README |
| irrelevant | best pizza recipe | 0.428 | 0.400 | – |
| irrelevant | football results yesterday | 0.469 | 0.461 | – |
| irrelevant | weather in Brasov | 0.429 | 0.409 | – |
| irrelevant | who won eurovision | 0.467 | 0.457 | – |
| irrelevant | how to train a puppy | 0.473 | 0.445 | – |
| irrelevant | cheap flights to paris | 0.396 | 0.359 | – |
| irrelevant | guitar chords for beginners | 0.470 | 0.436 | – |
| irrelevant | tesla stock price | 0.432 | 0.408 | – |

Relevant questions have a top-1 between **0.558 and 0.795**, irrelevant ones between **0.396 and
0.473**. `0.5` separates the two groups with a margin on both sides and stays closer to the
irrelevant group, so it errs on the permissive side: it keeps every relevant question's best
chunks and only trims the weakest tail (e.g. the 5th chunk of "how long are invoices kept",
0.473). With `k=20` and `0.5`, relevant questions still get 4 to 20 chunks.

Notes:
- The scores depend on the embedding model (`nomic-embed-text`) and the corpus; after changing
  either, measure again (the script used is a loop of `curl "…/search?k=5&minScore=0&q=…"`).
- Questions in Romanian score low against these English documents (e.g. "cât timp se păstrează
  notele": top-1 0.505, from an unrelated arXiv chunk), so they are close to the threshold and
  their results are unreliable; cross-lingual search is out of scope for S3T1.
- S4T1 (`retrieval-post`) calls with `minScore=0` to get the full top-N and cuts to k after
  reranking.

### Postman

`postman/retrieval-pre.postman_collection.json` (19 requests, each with tests):

- filters: search without filter, simple filter, AND, OR, `in`, numeric range on `page`, a web
  source by `source_url`, a `source_url` with parentheses (accepted, usually 0 chunks);
- invalid filters (`400` with the whitelist): unknown field, operator not allowed for the type,
  invalid number and `match`, injection attempt;
- query validation: normalized query (`breach  breach breach notification`), and `400` for
  `salut salut`, `kkkkkk`, `???` and `Salut, ce faci?`;
- threshold: an irrelevant question (`best pizza recipe`, `200` with `count: 0`) and the same
  question with `minScore=0`.

Import: Postman → *Import* → choose the file. The collection variable `baseUrl` is
`http://localhost:8083`. Ingest `resources/` first (`curl -X POST localhost:8081/ingest/resources`;
request 7 also needs the S2T1 web sources), then *Run collection*.

### End-to-end result

With the three sample PDFs (22 chunks, `APP_CHUNK_SIZE=300`) and the S2T1 web sources ingested
(217 chunks), default `minScore=0.5`:

| Request | Applied | Result |
|---------|---------|--------|
| no filter | `null` | 5 chunks from the three PDFs |
| simple | `source eq "retention-schedule-table.pdf"` | 2 chunks, all from that file (the 3rd is below 0.5) |
| AND | `source eq "data-protection-policy.pdf" AND page gte 2` | 5 chunks, all page 2 of the policy |
| OR | `source eq "retention-schedule-table.pdf" OR source eq "audit-report-two-columns.pdf"` | 8 chunks from both files (3 + 5) |
| range | `page gte 2 AND page lte 5` | 5 chunks (policy page 2); with `minScore=0` 10 chunks, arXiv pages 2–5 included |
| `source_url` | `source_url eq "https://www.gov.uk/data-protection"` | 3 chunks, all from GOV.UK |
| URL with parentheses | `source_url eq "https://en.wikipedia.org/wiki/Python_(programming_language)"` | `200`, 0 chunks (not ingested) |
| injection | `source:eq:x" \|\| $.page > 0 \|\| ...` | `400`, store not queried |
| normalized query | `breach   breach breach notification` | searched as `breach notification`, 3 chunks |
| rejected queries | `salut salut`, `kkkkkk`, `???`, `12345`, `ab`, `a a a a`, `Salut, ce faci?`, `Bună ziua` | `400 Invalid query`, nothing embedded |
| irrelevant | `best pizza recipe`, `weather in Brasov` | `200`, `count: 0` |
| relevant | `how long are exam results kept` | 3 chunks, best from retention-schedule-table.pdf (0.647) |

## S4T1: Reranker

`retrieval-post` returns better ordered chunks: it takes a wider top-N from `retrieval-pre` and
reorders it with a cross-encoder, which reads the question and each chunk together instead of
comparing two independent vectors.

### Architecture

```
client ──GET /search?q&k&n&filter&match&rerank──▶ retrieval-post :8084
                                                     │ 1. GET /search?q&k=N&minScore=0&filter&match
                                                     ▼
                                                  retrieval-pre :8083 ──▶ Ollama (embed q) + pgvector (top-N)
                                                     │ 2. POST /rerank {"query", "texts": [N chunks], "raw_scores": false}
                                                     ▼
                                                  reranker :8090 (text-embeddings-inference, BGE cross-encoder)
                                                     │ 3. sort by rerank score, keep k
                                                     ▼
                                                  response: k chunks with score, rerankScore, originalRank, latencies
```

1. **Candidates** (`RetrievalPreClient`, Spring `RestClient`): `retrieval-pre` is called with
   `k=N` and `minScore=0` (no threshold, so the reranker sees the full top-N); `q`, `filter` and
   `match` are passed on as encoded URI variables. The query and filter validation of S3T1 is
   reused: a `400` problem of `retrieval-pre` is returned to the client unchanged (same title,
   detail, `errors`, `allowedFields`, `syntax`). If `retrieval-pre` is down, times out or fails
   (5xx), the answer is `503 Retrieval unavailable` with the reason.
2. **Rerank** (`RerankerClient`): `POST {RERANKER_URL}/rerank` with the normalized query and the
   N chunk texts (`truncate: true`, so a chunk longer than the model's 512 tokens is cut instead of
   failing). The answer must contain exactly one finite score per text with distinct, valid
   indexes; anything else counts as an invalid answer.
3. **Order** (`RerankService`): highest rerank score first, equal scores keep their vector order,
   cut to k. Every chunk keeps its vector `score` and gets `rerankScore` and `originalRank`, so a
   demo shows how the order changed.
4. **Log**: one line per request with the query, n, k, filter, whether it was reranked and the
   latencies; `WARN` when the reranker failed, with the reason.

### Fallback

If the reranker is down, takes longer than `APP_RERANK_TIMEOUT` (default 5 s) or returns
something invalid, the request still succeeds: `200` with the original vector order cut to k,
`"reranked": false` and `"rerankError"` with the reason, and a `WARN` line in the log:

```
WARN  RerankService : Reranker failed for q="What chatbot problem does ...", keeping the original order: reranker is not reachable at http://localhost:8090 (connection refused)
```

Reasons: `reranker is not reachable at … (connection refused)`, `reranker timed out after 5000 ms`,
`reranker answered HTTP 413: …`, `reranker returned an invalid response (…)`,
`reranker returned 1 scores for 3 texts`, `reranker returned index 7 for 3 texts`,
`reranker returned index 0 twice`, `reranker returned an item without index or score`.
A `retrieval-pre` failure is not hidden: without candidates there is nothing to return (`503`).

### Model and pinned versions

| Component | Pinned to | Why |
|-----------|-----------|-----|
| Image | `ghcr.io/huggingface/text-embeddings-inference:cpu-1.9.4` (digest `sha256:2538ea1c9640d3763b15af668039d24172d063b42337b0c27796fc2be180c78d`) | Last patch of 1.9, released 2026-09-15; `cpu-1.10.0` was only 5 days old, `latest` is never used |
| Model (default) | `BAAI/bge-reranker-base`, revision `2cfc18c9415c912f9d8155881c133215df768a70` | Fast on CPU, measured gain within the 5 s timeout |
| Model (alternative) | `BAAI/bge-reranker-v2-m3`, revision `953dc6f6f85a1b2dbfca4c34a2796e7dde08d41e` | Multilingual and much better on the golden set, but 6–16 s per request on CPU |

The container is started with `--model-id ${RERANKER_MODEL} --revision ${RERANKER_REVISION}`, so a
model change on Hugging Face never changes the results. `GET localhost:8090/info` shows what is
loaded (`model_id`, `model_sha`, `version`); `POST /eval` copies it into its report. Switching to
v2-m3 (about 2.3 GB; the warm-up needs smaller batches on an 8 GB Docker VM):

```
RERANKER_MODEL=BAAI/bge-reranker-v2-m3 RERANKER_REVISION=953dc6f6f85a1b2dbfca4c34a2796e7dde08d41e RERANKER_MAX_BATCH_TOKENS=4096 docker compose up -d reranker
APP_RERANK_TIMEOUT=60s RERANKER_MODEL=BAAI/bge-reranker-v2-m3 ./mvnw -pl retrieval-post -am spring-boot:run
```

### API

`GET /search?q=<text>&k=<1..n>&n=<1..20>&filter=<field>:<op>:<value>&match=all|any&rerank=true|false`

| Parameter | Default | Meaning |
|-----------|---------|---------|
| `q` | – | Question, validated by `retrieval-pre` |
| `n` | `10` (`APP_RERANK_DEFAULT_N`) | Candidates taken from `retrieval-pre`, 1 to 20 (its maximum `k`) |
| `k` | `5`, or `n` when smaller | Chunks returned, `1 <= k <= n` |
| `filter`, `match` | – | Passed on to `retrieval-pre` (S3T1 syntax and whitelist) |
| `rerank` | `true` | `false` keeps the vector order (baseline for demos and the evaluation); the reranker is not called |

Any other parameter returns `400` (e.g. `minScore`: the cut happens after reranking, through `k`).

```
curl -G localhost:8084/search --data-urlencode "q=What chatbot problem does retrieval-augmented generation help to reduce?" -d k=3
curl -G localhost:8084/search --data-urlencode "q=What chatbot problem does retrieval-augmented generation help to reduce?" -d k=3 -d rerank=false
curl -G localhost:8084/search --data-urlencode "q=How long does the university keep security camera recordings?" -d k=3 --data-urlencode "filter=source:eq:retention-schedule-table.pdf"
```

Response (`200`, shortened). The best chunk was 10th in the vector order:

```
{"query":"What chatbot problem does retrieval-augmented generation help to reduce?","filter":null,"k":3,"n":10,
 "rerank":true,"reranked":true,"model":"BAAI/bge-reranker-base","candidates":10,"count":3,
 "latencyMs":{"search":57,"rerank":2739,"total":2796},
 "results":[{"rank":1,"originalRank":10,"content":"... This method helps reduce AI hallucinations ...","score":0.639,"rerankScore":0.996,"doc_id":"doc-b43f8e16786a1aa9","source":"en.wikipedia.org/wiki/Retrieval-augmented_generation","page":1,"chunk_index":1,"source_url":"https://en.wikipedia.org/wiki/Retrieval-augmented_generation"},
            {"rank":2,"originalRank":1,"score":0.757,"rerankScore":0.876, ...},
            {"rank":3,"originalRank":2,"score":0.681,"rerankScore":0.078, ...}]}
```

`originalQuery` appears when `retrieval-pre` normalized the query; `rerankError` only after a
reranker failure; `model` and `latencyMs.rerank` only when the reranker was called; `rerankScore`
only on reranked chunks. Errors: `400 Invalid request` (`k`, `n`, `rerank`, unknown parameter),
`400` problems of `retrieval-pre` passed on unchanged, `503 Retrieval unavailable`.

### Golden set

`retrieval-post/src/main/resources/eval/golden-set.json`: 30 English questions about the stable
sources (the three sample PDFs, the Wikipedia RAG article, the RAG paper on arXiv and the pgvector
README): 7 `direct` (the document's own words) and 23 `paraphrased` (other words, e.g. "security
camera recordings" for "CCTV footage", "a person took back their consent" for "withdrawal").

Relevance is marked by **source + a phrase of the answer**, never by `chunk_index`, so the set
survives a change of chunk size; a chunk is relevant when it matches any criterion of its question
(case and line breaks ignored):

```
{"id": "q02", "type": "paraphrased", "question": "How long does the university keep security camera recordings?",
 "relevant": [{ "source": "retention-schedule-table.pdf", "contains": "CCTV footage 30 days" }]}
```

The set was written from the documents before any measurement and not changed afterwards; every
criterion was only checked to match at least one stored chunk.

### Evaluation

`POST /eval?n=10` (needs `retrieval-pre` and the reranker running) searches every question twice,
`rerank=false` and `rerank=true`, through the same service as `GET /search`, each time with `k = n`
so the full order is known, and returns:

- **MRR@k**: mean of `1/rank` of the first relevant chunk (0 when it is not in the top k);
- **recall@k**: share of questions with a relevant chunk in the top k (the criteria of a question
  are alternatives, so this is the share of answered questions, also called hit rate);
- **latency p50/p95** (nearest rank) of the whole request and of the reranker call alone, after one
  uncounted warm-up request per variant;
- `candidateRecall`: share of questions with a relevant chunk anywhere in the top-N (the most any
  reordering can reach), per-type summary and per-question ranks, and the table below in `markdown`.

```
curl -X POST "localhost:8084/eval?n=10"
```

Raw reports: `retrieval-post/eval-results/` (one JSON file per model and N).

### Results

30 questions, 217 chunks (3 sample PDFs with `APP_CHUNK_SIZE=300` + the S2T1 web sources),
k = 3 and 5, CPU only (Docker Desktop, 12 CPUs, 8 GB). The vector order is the same in every row;
a relevant chunk is in the top-10 and in the top-20 for 28 of 30 questions (q21 and q23 are never
found by the vector search, so no reranker can fix them).

| Variant | MRR@3 | recall@3 | MRR@5 | recall@5 | request p50 ms | request p95 ms | reranker p50 ms | reranker p95 ms |
|---------|------:|------:|------:|------:|------:|------:|------:|------:|
| vector order (no rerank) | 0.672 | 0.833 | 0.681 | 0.867 | 51 | 70 | – | – |
| **bge-reranker-base, N=10 (default)** | **0.700** | **0.867** | **0.715** | **0.933** | 897 | 2203 | 868 | 2168 |
| bge-reranker-base, N=20 | 0.639 | 0.833 | 0.654 | 0.900 | 2518 | 3923 | 2488 | 3891 |
| bge-reranker-v2-m3, N=10 | 0.900 | 0.933 | 0.900 | 0.933 | 5832 | 15060 | 5800 | 15018 |
| bge-reranker-v2-m3, N=20 | 0.883 | 0.900 | 0.883 | 0.900 | 15987 | 30713 | 15955 | 30679 |

By question type (k=5, N=10):

| Type | Questions | MRR@5 vector | MRR@5 base | MRR@5 v2-m3 | recall@5 vector | recall@5 base | recall@5 v2-m3 |
|------|------:|------:|------:|------:|------:|------:|------:|
| direct | 7 | 0.833 | 0.814 | 0.929 | 1.000 | 1.000 | 1.000 |
| paraphrased | 23 | 0.634 | 0.685 | 0.891 | 0.826 | 0.913 | 0.913 |

What the numbers say:

- **The default (base, N=10) improves both metrics**: MRR@5 +0.034, recall@5 +0.067 (two more
  questions answered in the top 5, e.g. "What chatbot problem does RAG help to reduce?" moves from
  10th to 1st). The gain comes from the paraphrased questions; on direct questions the vector
  search is already good and base slightly lowers MRR (e.g. q25 "HNSW index for cosine distance"
  1st → 5th).
- **A wider N is not better with the base model**: N=20 adds distractors, lowers MRR@5 below the
  vector order (0.654 vs 0.681) and doubles the reranker time; recall@5 still rises (0.900).
- **bge-reranker-v2-m3 is clearly better** (MRR@5 0.900, +0.22; 26 of 30 questions answered at
  rank 1) but on CPU it costs 6 s (p50) to 15 s (p95) at N=10, more than the 5 s timeout, so with
  the default timeout every request would fall back. It is the right choice with a GPU or when a
  slower answer is acceptable (`APP_RERANK_TIMEOUT=60s`).
- **Choice**: `bge-reranker-base` with N=10 as the default: measured gain on both metrics at about
  0.9 s added latency (p50; 2.2 s p95). Added latency of the default: ~0.85 s p50, ~2.1 s p95 on
  top of a ~50 ms vector search.
- **Romanian questions** (not in the golden set, only a check with v2-m3): when the answer is among
  the candidates the multilingual reranker moves it up ("Cine aprobă politica de protecție a
  datelor?": the "approved by the management board" chunk 2nd → 1st; "Ce a constatat auditul
  despre instruirea angajaților din IT?": "Finding A2: twelve employees in IT" 4th → 1st). When the
  vector search does not find it at all ("Cât timp se păstrează înregistrările camerelor video?"),
  the reranker cannot help and all rerank scores stay near 0. The embedding model, not the reranker,
  limits cross-lingual search.

### Postman

`postman/retrieval-post.postman_collection.json` (10 requests, each with tests): reranked search,
the same question with `rerank=false`, a filter (`source eq`) and an OR filter, an invalid query and
an invalid filter (`400` passed on from `retrieval-pre`), `k > n`, `n = 21`, `k = 0` and
`rerank=maybe` (`400`). Request 1 also accepts the fallback answer, so it can be run again with the
reranker stopped (`docker stop edupulse-reranker`). `baseUrl` is `http://localhost:8084`.

### End-to-end result

With pgvector, Ollama and the reranker in Docker, `retrieval-pre` and `retrieval-post` running and
the 217 chunks above:

| Check | Result |
|-------|--------|
| `POST /eval` (base, N=10) | table above, 0 reranker failures, reproducible on a second run |
| reranked vs `rerank=false` | "reduce AI hallucinations" chunk 10th → 1st; vector scores kept, `rerankScore` added |
| filter `source:eq:retention-schedule-table.pdf` | 3 candidates, all from that file, reranked |
| `q=salut salut`, `filter=author:eq:smith` | `400 Invalid query` / `400 Invalid filter` with the whitelist, from `retrieval-pre` |
| `k=10&n=5` | `400 Invalid request` |
| `q=AI` | `200` (allowed acronym, see S3T1) |
| `docker stop edupulse-reranker` | `200`, `reranked: false`, `rerankError: reranker is not reachable at http://localhost:8090 (connection refused)`, original order, `WARN` logged; after `docker start` reranked again |
| v2-m3 with the default 5 s timeout | `200`, `reranked: false`, `rerankError: reranker timed out after 5000 ms` |
| `retrieval-pre` stopped | `503 Retrieval unavailable` |
| Postman collection | 28 of 28 tests passed |

## Tests

```
./mvnw test
```

Runs the tests of all modules (345 tests). They need neither Docker, Ollama, the reranker nor
internet access: `ingest-dynamic` tests serve their HTML pages, PDFs and a fake GitHub API from a
local HTTP server on `127.0.0.1`, `retrieval-post` tests replace `retrieval-pre` and the reranker
with local HTTP servers the same way; the vector store is mocked.

| Module | What is tested |
|--------|----------------|
| `ingest-common` | chunker, PDF parser, identifiers (file and URL `doc_id`), chunk metadata |
| `ingest-static` | PDF ingestion service (incl. folder batch with a broken file) and REST controller |
| `ingest-dynamic` | URL validation, fetching (redirect, 404, timeout, size limit, connection refused), format detection, HTML boilerplate removal, Markdown cleaning, GitHub README resolution, ingestion service (web page, remote PDF, README, skip unchanged, conflict, batch with failures), REST controller (201/200/400/409/422/502) |
| `retrieval-pre` | whitelist (fields, types, operators, value formats, URLs with parentheses), filter parsing and validation (valid filters, unknown field or operator, operator not allowed for the type, invalid numbers, malformed syntax, too many filters or `in` values, injection attempts), conversion to `Filter.Expression` (AND, OR, `in`) and to the pgvector JSON path (hostile values stay literals), query validation (each rule with rejected and near-miss accepted cases, normalization, allowed acronyms), search service (threshold passed to the store, `0` keeps everything, null filter, hit mapping), REST controller (200 with and without filter, 400 for filters and queries without calling the store, `minScore`, 503) |
| `retrieval-post` | retrieval-pre client (top-N with `minScore=0`, encoded `q`/`filter`/`match`, 400 problem kept with all its fields, 5xx, connection refused, invalid body), reranker client (scores mapped back by index, request body, connection refused, timeout, HTTP error, non-JSON, too few scores, index out of range or repeated, missing score, `/info`), reranking (order by score, ties keep the vector order, cut to k, fewer candidates than k, zero candidates, `rerank=false` without calling the reranker, fallback on every failure), REST controller end to end against fake servers (200 reranked, defaults, filter passed on, fallback when the reranker is down / slow / invalid, 400 of retrieval-pre passed on unchanged, 503, validation of `k`, `n`, `rerank` and unknown parameters), MRR, recall and percentiles on hand-computed cases, golden set (20–30 English questions, criteria by source and phrase), evaluator (both orders, failures counted, report and table), `/eval` endpoint, application context |

A single module: `./mvnw -pl ingest-dynamic -am test`.
