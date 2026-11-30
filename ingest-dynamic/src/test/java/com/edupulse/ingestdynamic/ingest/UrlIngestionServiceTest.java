package com.edupulse.ingestdynamic.ingest;

import com.edupulse.ingestcommon.chunk.StructureAwareChunker;
import com.edupulse.ingestcommon.document.ChunkMetadata;
import com.edupulse.ingestcommon.document.ChunkRepository;
import com.edupulse.ingestcommon.document.DocumentConflictException;
import com.edupulse.ingestcommon.document.DocumentIdentity;
import com.edupulse.ingestcommon.document.IngestionResult;
import com.edupulse.ingestcommon.document.InvalidDocumentException;
import com.edupulse.ingestcommon.pdf.PdfParser;
import com.edupulse.ingestcommon.support.TestPdfs;
import com.edupulse.ingestdynamic.extract.ContentExtractor;
import com.edupulse.ingestdynamic.extract.HtmlTextExtractor;
import com.edupulse.ingestdynamic.extract.MarkdownTextCleaner;
import com.edupulse.ingestdynamic.fetch.RepositoryDocsResolver;
import com.edupulse.ingestdynamic.fetch.SourceFetchException;
import com.edupulse.ingestdynamic.fetch.WebFetcher;
import com.edupulse.ingestdynamic.support.LocalHttpServer;
import com.edupulse.ingestdynamic.support.TestPages;
import com.edupulse.ingestdynamic.support.TestProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UrlIngestionServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:15:30Z");
    private static final byte[] REMOTE_PDF = TestPdfs.pdf(
            List.of("Guidelines on consent", "Consent must be freely given, specific, informed and unambiguous."),
            List.of("Withdrawal", "Withdrawing consent must be as easy as giving it."));
    private static final String README = """
            # Widgets

            [![CI](https://ci.example/badge.svg)](https://ci.example)

            Widgets stores **embeddings** next to your data. Read the [guide](docs/guide.md).

            ## Install

            ```sh
            make install
            ```
            """;

    private final LocalHttpServer server = new LocalHttpServer();
    private VectorStore vectorStore;
    private ChunkRepository chunkRepository;
    private UrlIngestionService service;

    @BeforeEach
    void setUp() {
        server.serve("/guidance/retention.html", "text/html; charset=utf-8", TestPages.articleWithBoilerplate())
                .serve("/files/consent-guidelines.pdf", "application/pdf", REMOTE_PDF)
                .serve("/repos/acme/widgets/readme", "application/vnd.github.raw; charset=utf-8", README)
                .serve("/empty.html", "text/html", "<html><body><nav><a href='/'>Home</a></nav></body></html>");

        var properties = TestProperties.properties(server.url(""));
        vectorStore = mock(VectorStore.class);
        chunkRepository = mock(ChunkRepository.class);
        when(chunkRepository.findChecksum(any())).thenReturn(Optional.empty());
        service = new UrlIngestionService(
                new RepositoryDocsResolver(properties.githubApiUrl()),
                new WebFetcher(properties, Clock.fixed(NOW, ZoneOffset.UTC)),
                new ContentExtractor(new PdfParser(), new HtmlTextExtractor(), new MarkdownTextCleaner()),
                new StructureAwareChunker(properties.chunkSize(), properties.chunkOverlap()),
                vectorStore, chunkRepository);
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void ingestsAWebPageWithoutBoilerplateAndWithSourceUrlAndFetchDate() {
        String url = server.url("/guidance/retention.html");

        IngestionResult result = service.ingest(url);

        List<Document> stored = storedDocuments(1).getFirst();
        assertThat(result.status()).isEqualTo(IngestionResult.Status.INGESTED);
        assertThat(result.docId()).isEqualTo(DocumentIdentity.urlDocId(url));
        assertThat(result.chunkCount()).isEqualTo(stored.size()).isGreaterThan(1);
        assertThat(stored).allSatisfy(doc -> {
            assertThat(doc.getMetadata())
                    .containsEntry(ChunkMetadata.SOURCE_URL, url)
                    .containsEntry(ChunkMetadata.FETCHED_AT, "2026-11-30T10:15:30Z")
                    .containsEntry(ChunkMetadata.SOURCE, "127.0.0.1/guidance/retention.html")
                    .containsEntry(ChunkMetadata.PAGE, 1)
                    .containsKeys(ChunkMetadata.DOC_ID, ChunkMetadata.VERSION, ChunkMetadata.CHUNK_INDEX,
                            ChunkMetadata.CHECKSUM);
            assertThat(doc.getText()).doesNotContain(TestPages.BOILERPLATE_MARKERS);
        });
        assertThat(stored.getFirst().getText()).startsWith("How long should personal data be kept?");
    }

    @Test
    void ingestsARemotePdfPageByPage() {
        String url = server.url("/files/consent-guidelines.pdf");

        IngestionResult result = service.ingest(url);

        List<Document> stored = storedDocuments(1).getFirst();
        assertThat(result.status()).isEqualTo(IngestionResult.Status.INGESTED);
        assertThat(stored).extracting(doc -> doc.getMetadata().get(ChunkMetadata.PAGE)).containsExactly(1, 2);
        assertThat(stored).extracting(doc -> doc.getMetadata().get(ChunkMetadata.CHECKSUM))
                .containsOnly(DocumentIdentity.checksum(REMOTE_PDF));
        assertThat(stored.getFirst().getMetadata()).containsEntry(ChunkMetadata.SOURCE_URL, url);
    }

    @Test
    void ingestsAGitHubRepositoryReadmeThroughTheApi() {
        IngestionResult result = service.ingest("https://github.com/acme/widgets");

        List<Document> stored = storedDocuments(1).getFirst();
        assertThat(result.status()).isEqualTo(IngestionResult.Status.INGESTED);
        assertThat(server.requestHeaders().getLast()).containsEntry("Accept", List.of("application/vnd.github.raw"));
        assertThat(stored.getFirst().getMetadata())
                .containsEntry(ChunkMetadata.SOURCE_URL, "https://github.com/acme/widgets")
                .containsEntry(ChunkMetadata.SOURCE, "github.com/acme/widgets");
        assertThat(stored.getFirst().getText())
                .isEqualTo("Widgets\n\nWidgets stores embeddings next to your data. Read the guide.\n\n"
                        + "Install\n\nmake install");
    }

    @Test
    void skipsAnUnchangedUrlInsteadOfStoringDuplicates() {
        String url = server.url("/guidance/retention.html");
        service.ingest(url);
        String checksum = (String) storedDocuments(1).getFirst().getFirst().getMetadata().get(ChunkMetadata.CHECKSUM);
        when(chunkRepository.findChecksum(DocumentIdentity.urlDocId(url))).thenReturn(Optional.of(checksum));
        when(chunkRepository.countChunks(DocumentIdentity.urlDocId(url))).thenReturn(4);

        IngestionResult again = service.ingest(url);

        assertThat(again.status()).isEqualTo(IngestionResult.Status.SKIPPED);
        assertThat(again.chunkCount()).isEqualTo(4);
        verify(vectorStore, times(1)).add(anyList());
    }

    @Test
    void rejectsAChangedUrlWithAConflict() {
        String url = server.url("/guidance/retention.html");
        when(chunkRepository.findChecksum(DocumentIdentity.urlDocId(url))).thenReturn(Optional.of("old-checksum"));

        assertThatThrownBy(() -> service.ingest(url)).isInstanceOf(DocumentConflictException.class);
        verify(vectorStore, never()).add(anyList());
    }

    @Test
    void failsForAPageWithoutReadableText() {
        assertThatThrownBy(() -> service.ingest(server.url("/empty.html")))
                .isInstanceOf(InvalidDocumentException.class)
                .hasMessageContaining("No readable text");
        verify(vectorStore, never()).add(anyList());
    }

    @Test
    void failsWhenTheSourceIsMissing() {
        assertThatThrownBy(() -> service.ingest(server.url("/gone.html")))
                .isInstanceOf(SourceFetchException.class)
                .hasMessageContaining("HTTP 404");
    }

    @Test
    void batchLogsFailedSourcesAndContinuesWithTheRest() {
        List<String> urls = List.of(
                server.url("/guidance/retention.html"),
                server.url("/gone.html"),
                "ftp://files.example.org/data.pdf",
                server.url("/files/consent-guidelines.pdf"));

        List<IngestionResult> results = service.ingestAll(urls);

        assertThat(results).extracting(IngestionResult::status).containsExactly(
                IngestionResult.Status.INGESTED, IngestionResult.Status.FAILED,
                IngestionResult.Status.FAILED, IngestionResult.Status.INGESTED);
        assertThat(results.get(1).message()).contains("HTTP 404");
        assertThat(results.get(2).message()).contains("Only http and https");
        assertThat(results.get(2).docId()).isNull();
        verify(vectorStore, times(2)).add(anyList());
    }

    @Test
    void hidesCredentialsOfRejectedUrls() {
        List<IngestionResult> results = service.ingestAll(List.of("https://admin:s3cret@example.org/page"));

        assertThat(results.getFirst().source()).isEqualTo("https://***@example.org/page");
        assertThat(results.getFirst().status()).isEqualTo(IngestionResult.Status.FAILED);
    }

    @SuppressWarnings("unchecked")
    private List<List<Document>> storedDocuments(int calls) {
        ArgumentCaptor<List<Document>> captor = ArgumentCaptor.forClass(List.class);
        verify(vectorStore, times(calls)).add(captor.capture());
        return captor.getAllValues();
    }
}
