package com.edupulse.ingestdynamic.ingest;

import com.edupulse.ingestcommon.chunk.Chunk;
import com.edupulse.ingestcommon.chunk.StructureAwareChunker;
import com.edupulse.ingestcommon.document.ChunkDocuments;
import com.edupulse.ingestcommon.document.ChunkMetadata;
import com.edupulse.ingestcommon.document.ChunkRepository;
import com.edupulse.ingestcommon.document.DocumentConflictException;
import com.edupulse.ingestcommon.document.DocumentIdentity;
import com.edupulse.ingestcommon.document.IngestionResult;
import com.edupulse.ingestcommon.document.InvalidDocumentException;
import com.edupulse.ingestdynamic.extract.ContentExtractor;
import com.edupulse.ingestdynamic.extract.ExtractedContent;
import com.edupulse.ingestdynamic.fetch.FetchTarget;
import com.edupulse.ingestdynamic.fetch.FetchedContent;
import com.edupulse.ingestdynamic.fetch.RepositoryDocsResolver;
import com.edupulse.ingestdynamic.fetch.SourceUrl;
import com.edupulse.ingestdynamic.fetch.WebFetcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * S2T1: fetch an internet source (web page, remote PDF or repository README), keep only its
 * readable text, chunk it, embed the chunks and store them with the shared metadata plus
 * {@code source_url} and {@code fetched_at}.
 */
@Service
public class UrlIngestionService {

    private static final Logger log = LoggerFactory.getLogger(UrlIngestionService.class);
    private static final Pattern CREDENTIALS = Pattern.compile("//[^/?#@]*@");

    private final RepositoryDocsResolver resolver;
    private final WebFetcher fetcher;
    private final ContentExtractor extractor;
    private final StructureAwareChunker chunker;
    private final VectorStore vectorStore;
    private final ChunkRepository chunkRepository;

    public UrlIngestionService(RepositoryDocsResolver resolver, WebFetcher fetcher, ContentExtractor extractor,
                               StructureAwareChunker chunker, VectorStore vectorStore,
                               ChunkRepository chunkRepository) {
        this.resolver = resolver;
        this.fetcher = fetcher;
        this.extractor = extractor;
        this.chunker = chunker;
        this.vectorStore = vectorStore;
        this.chunkRepository = chunkRepository;
    }

    public IngestionResult ingest(String rawUrl) {
        SourceUrl url = SourceUrl.parse(rawUrl);
        String docId = DocumentIdentity.urlDocId(url.value());
        FetchTarget target = resolver.resolve(url);
        if (!target.uri().equals(url.uri())) {
            log.info("Fetching {} via {}", url.value(), target.uri());
        }

        long start = System.currentTimeMillis();
        FetchedContent fetched = fetcher.fetch(target.uri(), target.headers());
        ExtractedContent content = extractor.extract(fetched, target.expectedFormat());

        Optional<String> storedChecksum = chunkRepository.findChecksum(docId);
        if (storedChecksum.isPresent()) {
            if (storedChecksum.get().equals(content.checksum())) {
                int count = chunkRepository.countChunks(docId);
                log.info("Skipped {} ({}): already ingested with the same checksum", url.value(), docId);
                return new IngestionResult(docId, url.value(), IngestionResult.Status.SKIPPED, count,
                        "Already ingested, content unchanged");
            }
            log.warn("Rejected {} ({}): stored with a different checksum", url.value(), docId);
            throw new DocumentConflictException(docId, url.value());
        }

        List<Chunk> chunks = chunker.chunk(content.pages());
        if (chunks.isEmpty()) {
            throw new InvalidDocumentException("No readable text at " + url.value());
        }
        Map<String, Object> webMetadata = Map.of(
                ChunkMetadata.SOURCE_URL, url.value(),
                ChunkMetadata.FETCHED_AT, fetched.fetchedAt().toString());
        List<Document> documents = ChunkDocuments.toDocuments(docId, url.displayName(), content.checksum(), chunks,
                webMetadata);
        vectorStore.add(documents);
        log.info("Ingested {} ({}): {}, {} pages, {} chunks in {} ms", url.value(), docId, content.format(),
                content.pages().size(), documents.size(), System.currentTimeMillis() - start);

        return new IngestionResult(docId, url.value(), IngestionResult.Status.INGESTED, documents.size(),
                "Ingested " + content.format() + " with " + content.pages().size() + " page(s)");
    }

    /** Ingests every URL in order; a failed source is logged and reported, and the batch goes on. */
    public List<IngestionResult> ingestAll(List<String> urls) {
        List<IngestionResult> results = new ArrayList<>(urls.size());
        for (String rawUrl : urls) {
            try {
                results.add(ingest(rawUrl));
            } catch (RuntimeException e) {
                String shown = hideCredentials(rawUrl);
                log.error("Failed to ingest {}: {}", shown, e.getMessage());
                results.add(new IngestionResult(docIdOrNull(rawUrl), shown, IngestionResult.Status.FAILED, 0,
                        e.getMessage()));
            }
        }
        log.info("Batch finished: {} sources, {} ingested, {} skipped, {} failed", results.size(),
                count(results, IngestionResult.Status.INGESTED), count(results, IngestionResult.Status.SKIPPED),
                count(results, IngestionResult.Status.FAILED));
        return results;
    }

    /** Masks {@code user:password@} so a rejected URL never leaks credentials into logs or responses. */
    static String hideCredentials(String rawUrl) {
        return rawUrl == null ? null : CREDENTIALS.matcher(rawUrl).replaceFirst("//***@");
    }

    private static String docIdOrNull(String rawUrl) {
        try {
            return DocumentIdentity.urlDocId(SourceUrl.parse(rawUrl).value());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static long count(List<IngestionResult> results, IngestionResult.Status status) {
        return results.stream().filter(result -> result.status() == status).count();
    }
}
