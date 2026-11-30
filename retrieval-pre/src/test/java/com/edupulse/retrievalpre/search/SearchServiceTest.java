package com.edupulse.retrievalpre.search;

import com.edupulse.retrievalpre.filter.FilterParser;
import com.edupulse.retrievalpre.filter.SearchFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchServiceTest {

    private static final SearchQuery QUERY = new SearchQuery("retention period", "retention period");

    private VectorStore vectorStore;
    private SearchService service;

    @BeforeEach
    void setUp() {
        vectorStore = mock(VectorStore.class);
        service = new SearchService(vectorStore);
    }

    @Test
    void withoutAFilterRunsTheStandardSearch() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        SearchResult result = service.search(QUERY, 5, 0.5, null);

        SearchRequest request = captureRequest();
        assertThat(request.getQuery()).isEqualTo("retention period");
        assertThat(request.getTopK()).isEqualTo(5);
        assertThat(request.getFilterExpression()).isNull();
        assertThat(result.filter()).isNull();
        assertThat(result.count()).isZero();
    }

    @Test
    void passesTheMinimumScoreAsTheSimilarityThreshold() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        SearchResult result = service.search(QUERY, 5, 0.62, null);

        assertThat(captureRequest().getSimilarityThreshold()).isEqualTo(0.62);
        assertThat(result.minScore()).isEqualTo(0.62);
    }

    @Test
    void minScoreZeroKeepsEveryChunk() {
        List<Document> documents = List.of(chunk("1", 0.9), chunk("2", 0.3), chunk("3", 0.01));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(documents);

        SearchResult result = service.search(QUERY, 20, 0.0, null);

        assertThat(captureRequest().getSimilarityThreshold()).isZero();
        assertThat(result.count()).isEqualTo(3);
        assertThat(result.results()).extracting(SearchHit::score).containsExactly(0.9, 0.3, 0.01);
    }

    @Test
    void nothingAboveTheThresholdIsAnEmptyResultNotAnError() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        SearchResult result = service.search(new SearchQuery("best pizza recipe", "best pizza recipe"), 5, 0.6, null);

        assertThat(result.count()).isZero();
        assertThat(result.results()).isEmpty();
    }

    @Test
    void searchesTheNormalizedTextAndReportsTheOriginal() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        SearchResult result = service.search(new SearchQuery("breach", "breach breach breach"), 5, 0.5, null);

        assertThat(captureRequest().getQuery()).isEqualTo("breach");
        assertThat(result.query()).isEqualTo("breach");
        assertThat(result.originalQuery()).isEqualTo("breach breach breach");
    }

    @Test
    void passesTheFilterAsATypedExpression() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        SearchFilter filter = FilterParser.parse(List.of("source:eq:a.pdf", "page:gte:2"), "all");

        SearchResult result = service.search(QUERY, 3, 0.5, filter);

        Filter.Expression expression = captureRequest().getFilterExpression();
        assertThat(expression).isNotNull();
        assertThat(expression.type()).isEqualTo(Filter.ExpressionType.AND);
        assertThat(result.filter()).isEqualTo("source eq \"a.pdf\" AND page gte 2");
        assertThat(result.originalQuery()).isNull();
    }

    @Test
    void mapsDocumentsToHitsWithTheirMetadata() {
        Document pdfChunk = Document.builder().id("1").text("Invoices are kept 10 years.").score(0.82)
                .metadata(Map.of("doc_id", "doc-1", "source", "retention-schedule-table.pdf", "page", 1,
                        "chunk_index", 0, "version", 1, "checksum", "abc"))
                .build();
        Document webChunk = Document.builder().id("2").text("Data protection law").score(0.71)
                .metadata(Map.of("doc_id", "doc-2", "source", "www.gov.uk/data-protection", "page", 1,
                        "chunk_index", 3, "source_url", "https://www.gov.uk/data-protection"))
                .build();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(pdfChunk, webChunk));

        SearchResult result = service.search(QUERY, 5, 0.5, null);

        assertThat(result.count()).isEqualTo(2);
        assertThat(result.results().getFirst()).isEqualTo(new SearchHit("Invoices are kept 10 years.", 0.82,
                "doc-1", "retention-schedule-table.pdf", 1, 0, null));
        assertThat(result.results().get(1).sourceUrl()).isEqualTo("https://www.gov.uk/data-protection");
        assertThat(result.results().get(1).chunkIndex()).isEqualTo(3);
    }

    @Test
    void logTextRemovesLineBreaksAndShortens() {
        assertThat(LogText.of("a\r\nINFO forged line")).isEqualTo("a??INFO forged line");
        assertThat(LogText.of("x".repeat(500))).hasSize(203);
    }

    private static Document chunk(String id, double score) {
        return Document.builder().id(id).text("chunk " + id).score(score)
                .metadata(Map.of("doc_id", "doc-" + id, "source", "a.pdf", "page", 1, "chunk_index", 0))
                .build();
    }

    private SearchRequest captureRequest() {
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());
        return captor.getValue();
    }
}
