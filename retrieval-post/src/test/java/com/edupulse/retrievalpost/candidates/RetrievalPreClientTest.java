package com.edupulse.retrievalpost.candidates;

import com.edupulse.retrievalpost.support.FakeHttpServer;
import com.edupulse.retrievalpost.support.TestProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.web.client.RestClient;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetrievalPreClientTest {

    static final String TWO_CANDIDATES = """
            {"query":"invoice retention","originalQuery":"invoice  retention","k":20,"minScore":0.0,"filter":null,"count":2,
             "results":[
              {"content":"Invoices are kept for 10 years.","score":0.81,"doc_id":"doc-1","source":"a.pdf","page":1,"chunk_index":0},
              {"content":"RAG paper","score":0.52,"doc_id":"doc-2","source":"arxiv.org/pdf/2005.11401","page":3,"chunk_index":14,
               "source_url":"https://arxiv.org/pdf/2005.11401"}]}
            """;

    private FakeHttpServer pre;

    @BeforeEach
    void setUp() {
        pre = new FakeHttpServer();
    }

    @AfterEach
    void tearDown() {
        pre.close();
    }

    private RetrievalPreClient client(String url) {
        return new RetrievalPreClient(RestClient.builder(), TestProperties.rerank(url, "http://127.0.0.1:1"));
    }

    @Test
    void returnsTheCandidatesWithTheirMetadata() {
        pre.json("/search", 200, TWO_CANDIDATES);

        CandidateList list = client(pre.baseUrl()).search("invoice  retention", 20, List.of(), null);

        assertThat(list.query()).isEqualTo("invoice retention");
        assertThat(list.originalQuery()).isEqualTo("invoice  retention");
        assertThat(list.filter()).isNull();
        assertThat(list.results()).hasSize(2);
        assertThat(list.results().getFirst()).isEqualTo(
                new Candidate("Invoices are kept for 10 years.", 0.81, "doc-1", "a.pdf", 1, 0, null));
        assertThat(list.results().get(1).sourceUrl()).isEqualTo("https://arxiv.org/pdf/2005.11401");
    }

    @Test
    void asksForNCandidatesWithoutThresholdAndPassesFiltersEncoded() {
        pre.json("/search", 200, TWO_CANDIDATES);

        client(pre.baseUrl()).search("tom & jerry + more", 12,
                List.of("source:in:a.pdf,b.pdf", "source_url:eq:https://x.org/p?a=1&b=2"), "any");

        Map<String, List<String>> params = queryParams(pre.requests().getFirst().uri().getRawQuery());
        assertThat(params.get("q")).containsExactly("tom & jerry + more");
        assertThat(params.get("k")).containsExactly("12");
        assertThat(params.get("minScore")).containsExactly("0");
        assertThat(params.get("filter")).containsExactly("source:in:a.pdf,b.pdf", "source_url:eq:https://x.org/p?a=1&b=2");
        assertThat(params.get("match")).containsExactly("any");
    }

    @Test
    void leavesOutMissingQueryAndMatch() {
        pre.json("/search", 200, TWO_CANDIDATES);

        client(pre.baseUrl()).search(null, 5, List.of(), null);

        Map<String, List<String>> params = queryParams(pre.requests().getFirst().uri().getRawQuery());
        assertThat(params).containsOnlyKeys("k", "minScore");
    }

    @Test
    void passesOnA400ProblemWithAllItsFields() {
        pre.json("/search", 400, """
                {"type":"about:blank","title":"Invalid filter","status":400,"detail":"unknown field 'author'",
                 "instance":"/search","errors":["unknown field 'author'"],"allowedMatch":["all","any"]}
                """);

        assertThatThrownBy(() -> client(pre.baseUrl()).search("x", 20, List.of("author:eq:smith"), null))
                .isInstanceOfSatisfying(RetrievalPreRejectedException.class, e -> {
                    ProblemDetail problem = e.getProblem();
                    assertThat(problem.getStatus()).isEqualTo(400);
                    assertThat(problem.getTitle()).isEqualTo("Invalid filter");
                    assertThat(problem.getDetail()).isEqualTo("unknown field 'author'");
                    assertThat(problem.getInstance()).isNull();
                    assertThat(problem.getProperties()).containsEntry("errors", List.of("unknown field 'author'"))
                            .containsEntry("allowedMatch", List.of("all", "any"));
                });
    }

    @Test
    void a4xxWithoutJsonStillBecomesARejection() {
        pre.respond("/search", 404, "text/plain", "not found", java.time.Duration.ZERO);

        assertThatThrownBy(() -> client(pre.baseUrl()).search("x", 20, List.of(), null))
                .isInstanceOfSatisfying(RetrievalPreRejectedException.class, e -> {
                    assertThat(e.getProblem().getStatus()).isEqualTo(404);
                    assertThat(e.getProblem().getDetail()).contains("HTTP 404");
                });
    }

    @Test
    void a5xxMeansUnavailableWithItsDetail() {
        pre.json("/search", 503, """
                {"title":"Vector store unavailable","status":503,"detail":"The vector store could not be queried"}
                """);

        assertThatThrownBy(() -> client(pre.baseUrl()).search("x", 20, List.of(), null))
                .isInstanceOf(RetrievalPreUnavailableException.class)
                .hasMessageContaining("HTTP 503")
                .hasMessageContaining("The vector store could not be queried");
    }

    @Test
    void connectionRefusedMeansUnavailable() {
        String url = FakeHttpServer.closedPortUrl();

        assertThatThrownBy(() -> client(url).search("x", 20, List.of(), null))
                .isInstanceOf(RetrievalPreUnavailableException.class)
                .hasMessage("retrieval-pre is not reachable at " + url + " (connection refused)");
    }

    @Test
    void aBodyThatIsNotASearchResultMeansUnavailable() {
        pre.json("/search", 200, "[1, 2, 3]");

        assertThatThrownBy(() -> client(pre.baseUrl()).search("x", 20, List.of(), null))
                .isInstanceOf(RetrievalPreUnavailableException.class)
                .hasMessageContaining("invalid response");
    }

    /** Decodes a raw query; a '+' that was not encoded would turn into a space and fail the checks. */
    static Map<String, List<String>> queryParams(String rawQuery) {
        Map<String, List<String>> params = new LinkedHashMap<>();
        for (String pair : rawQuery.split("&")) {
            String[] parts = pair.split("=", 2);
            params.computeIfAbsent(URLDecoder.decode(parts[0], StandardCharsets.UTF_8), key -> new ArrayList<>())
                    .add(parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
        }
        return params;
    }
}
