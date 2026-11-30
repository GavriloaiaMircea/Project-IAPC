package com.edupulse.retrievalpost.web;

import com.edupulse.retrievalpost.candidates.RetrievalPreClient;
import com.edupulse.retrievalpost.config.RerankProperties;
import com.edupulse.retrievalpost.rerank.RerankService;
import com.edupulse.retrievalpost.rerank.RerankerClient;
import com.edupulse.retrievalpost.support.FakeHttpServer;
import com.edupulse.retrievalpost.support.TestProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller, service and both HTTP clients together; retrieval-pre and the reranker are local
 * fake servers.
 */
class SearchControllerTest {

    private static final String THREE_CANDIDATES = """
            {"query":"how long are invoices kept","filter":null,"count":3,"results":[
              {"content":"Payroll records 5 years","score":0.70,"doc_id":"doc-a","source":"retention-schedule-table.pdf","page":1,"chunk_index":1},
              {"content":"RAG uses a retriever","score":0.65,"doc_id":"doc-b","source":"arxiv.org/pdf/2005.11401","page":2,"chunk_index":7,"source_url":"https://arxiv.org/pdf/2005.11401"},
              {"content":"Invoices are kept for 10 years","score":0.60,"doc_id":"doc-c","source":"audit-report-two-columns.pdf","page":1,"chunk_index":2}]}
            """;

    private FakeHttpServer pre;
    private FakeHttpServer tei;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        pre = new FakeHttpServer().json("/search", 200, THREE_CANDIDATES);
        tei = new FakeHttpServer().json("/rerank", 200,
                "[{\"index\":2,\"score\":0.98},{\"index\":0,\"score\":0.20},{\"index\":1,\"score\":0.001}]");
        mvc = mvc(TestProperties.rerank(pre.baseUrl(), tei.baseUrl()));
    }

    @AfterEach
    void tearDown() {
        pre.close();
        tei.close();
    }

    private static MockMvc mvc(RerankProperties properties) {
        RerankService service = new RerankService(new RetrievalPreClient(RestClient.builder(), properties),
                new RerankerClient(RestClient.builder(), properties), properties);
        return MockMvcBuilders.standaloneSetup(new SearchController(service, properties))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void returnsTheRerankedTopK() throws Exception {
        mvc.perform(get("/search").param("q", "how long are invoices kept").param("k", "2").param("n", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("how long are invoices kept"))
                .andExpect(jsonPath("$.k").value(2))
                .andExpect(jsonPath("$.n").value(3))
                .andExpect(jsonPath("$.rerank").value(true))
                .andExpect(jsonPath("$.reranked").value(true))
                .andExpect(jsonPath("$.rerankError").doesNotExist())
                .andExpect(jsonPath("$.model").value(TestProperties.MODEL))
                .andExpect(jsonPath("$.candidates").value(3))
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.latencyMs.search").isNumber())
                .andExpect(jsonPath("$.latencyMs.rerank").isNumber())
                .andExpect(jsonPath("$.latencyMs.total").isNumber())
                .andExpect(jsonPath("$.results[0].content").value("Invoices are kept for 10 years"))
                .andExpect(jsonPath("$.results[0].rank").value(1))
                .andExpect(jsonPath("$.results[0].originalRank").value(3))
                .andExpect(jsonPath("$.results[0].score").value(0.60))
                .andExpect(jsonPath("$.results[0].rerankScore").value(0.98))
                .andExpect(jsonPath("$.results[0].doc_id").value("doc-c"))
                .andExpect(jsonPath("$.results[0].chunk_index").value(2))
                .andExpect(jsonPath("$.results[1].originalRank").value(1));

        assertThat(pre.requests().getFirst().uri().getRawQuery()).contains("k=3").contains("minScore=0");
    }

    @Test
    void usesTheDefaultsKFiveAndNTwenty() throws Exception {
        mvc.perform(get("/search").param("q", "invoices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.k").value(5))
                .andExpect(jsonPath("$.n").value(20))
                .andExpect(jsonPath("$.count").value(3));

        assertThat(pre.requests().getFirst().uri().getRawQuery()).contains("k=20");
    }

    @Test
    void rerankFalseDoesNotCallTheReranker() throws Exception {
        mvc.perform(get("/search").param("q", "invoices").param("rerank", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rerank").value(false))
                .andExpect(jsonPath("$.reranked").value(false))
                .andExpect(jsonPath("$.model").doesNotExist())
                .andExpect(jsonPath("$.latencyMs.rerank").doesNotExist())
                .andExpect(jsonPath("$.results[0].originalRank").value(1))
                .andExpect(jsonPath("$.results[0].rerankScore").doesNotExist());

        assertThat(tei.requests()).isEmpty();
    }

    @Test
    void passesFiltersOnAndEchoesTheAppliedFilter() throws Exception {
        pre.json("/search", 200, """
                {"query":"retention","filter":"source eq \\"retention-schedule-table.pdf\\"","count":0,"results":[]}
                """);

        mvc.perform(get("/search").param("q", "retention")
                        .param("filter", "source:eq:retention-schedule-table.pdf").param("match", "all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filter").value("source eq \"retention-schedule-table.pdf\""))
                .andExpect(jsonPath("$.count").value(0))
                .andExpect(jsonPath("$.reranked").value(false));

        assertThat(pre.requests().getFirst().uri().getRawQuery())
                .contains("filter=source%3Aeq%3Aretention-schedule-table.pdf").contains("match=all");
        assertThat(tei.requests()).isEmpty();
    }

    @Test
    void rerankerDownGives200InTheOriginalOrder() throws Exception {
        MockMvc down = mvc(TestProperties.rerank(pre.baseUrl(), FakeHttpServer.closedPortUrl()));

        down.perform(get("/search").param("q", "invoices").param("k", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rerank").value(true))
                .andExpect(jsonPath("$.reranked").value(false))
                .andExpect(jsonPath("$.rerankError").value(containsString("reranker is not reachable")))
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.results[0].originalRank").value(1))
                .andExpect(jsonPath("$.results[1].originalRank").value(2));
    }

    @Test
    void rerankerTimeoutGives200InTheOriginalOrder() throws Exception {
        tei.respond("/rerank", 200, "application/json", "[]", Duration.ofSeconds(2));
        MockMvc slow = mvc(TestProperties.rerank(pre.baseUrl(), tei.baseUrl(), Duration.ofMillis(300)));

        slow.perform(get("/search").param("q", "invoices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reranked").value(false))
                .andExpect(jsonPath("$.rerankError").value("reranker timed out after 300 ms"))
                .andExpect(jsonPath("$.results[0].content").value("Payroll records 5 years"));
    }

    @Test
    void invalidRerankerAnswerGives200InTheOriginalOrder() throws Exception {
        tei.json("/rerank", 200, "{\"unexpected\":true}");

        mvc.perform(get("/search").param("q", "invoices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reranked").value(false))
                .andExpect(jsonPath("$.rerankError").value(containsString("invalid response")))
                .andExpect(jsonPath("$.results[0].originalRank").value(1));
    }

    @Test
    void passesOnTheProblemOfRetrievalPre() throws Exception {
        pre.json("/search", 400, """
                {"type":"about:blank","title":"Invalid query","status":400,"instance":"/search",
                 "detail":"The query only repeats the word 'salut'"}
                """);

        mvc.perform(get("/search").param("q", "salut salut"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid query"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("The query only repeats the word 'salut'"));

        assertThat(tei.requests()).isEmpty();
    }

    @Test
    void passesOnTheFilterWhitelistOfRetrievalPre() throws Exception {
        pre.json("/search", 400, """
                {"title":"Invalid filter","status":400,"detail":"unknown field 'author'","errors":["unknown field 'author'"],
                 "allowedFields":[{"field":"doc_id","type":"string","operators":["eq","ne","in"]}],
                 "allowedMatch":["all","any"],"syntax":"filter=<field>:<operator>:<value>"}
                """);

        mvc.perform(get("/search").param("q", "data").param("filter", "author:eq:smith"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid filter"))
                .andExpect(jsonPath("$.errors[0]").value("unknown field 'author'"))
                .andExpect(jsonPath("$.allowedFields[0].field").value("doc_id"))
                .andExpect(jsonPath("$.allowedMatch[1]").value("any"))
                .andExpect(jsonPath("$.syntax").value("filter=<field>:<operator>:<value>"));
    }

    @Test
    void retrievalPreDownGives503() throws Exception {
        MockMvc noPre = mvc(TestProperties.rerank(FakeHttpServer.closedPortUrl(), tei.baseUrl()));

        noPre.perform(get("/search").param("q", "invoices"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("Retrieval unavailable"))
                .andExpect(jsonPath("$.detail").value(containsString("retrieval-pre is not reachable")));
    }

    @Test
    void retrievalPreFailureGives503() throws Exception {
        pre.json("/search", 503, "{\"title\":\"Embedding model unavailable\",\"status\":503,\"detail\":\"check that Ollama is running\"}");

        mvc.perform(get("/search").param("q", "invoices"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(containsString("check that Ollama is running")));
    }

    @Test
    void rejectsKLargerThanN() throws Exception {
        expectBadRequest(get("/search").param("q", "x").param("k", "10").param("n", "5"), "must not be larger than 'n'");
    }

    @Test
    void rejectsNAboveTheMaximum() throws Exception {
        expectBadRequest(get("/search").param("q", "x").param("n", "21"), "'n' must be a whole number from 1 to 20");
    }

    @Test
    void rejectsKZeroAndNonNumbers() throws Exception {
        expectBadRequest(get("/search").param("q", "x").param("k", "0"), "'k' must be a whole number from 1 to 20");
        expectBadRequest(get("/search").param("q", "x").param("k", "five"), "'k' must be a whole number");
        expectBadRequest(get("/search").param("q", "x").param("n", "-3"), "'n' must be a whole number");
        expectBadRequest(get("/search").param("q", "x").param("k", "2", "3"), "'k' must be given only once");
    }

    @Test
    void aSmallNLowersTheDefaultK() throws Exception {
        mvc.perform(get("/search").param("q", "invoices").param("n", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.k").value(3));
    }

    @Test
    void rejectsAnInvalidRerankValue() throws Exception {
        expectBadRequest(get("/search").param("q", "x").param("rerank", "maybe"), "'rerank' must be true or false");
    }

    @Test
    void rejectsUnknownParameters() throws Exception {
        expectBadRequest(get("/search").param("q", "x").param("minScore", "0.5"), "Unknown parameter 'minScore'");
    }

    private void expectBadRequest(org.springframework.test.web.servlet.RequestBuilder request, String detail)
            throws Exception {
        mvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.detail").value(containsString(detail)));
        assertThat(pre.requests()).isEmpty();
        assertThat(tei.requests()).isEmpty();
    }
}
