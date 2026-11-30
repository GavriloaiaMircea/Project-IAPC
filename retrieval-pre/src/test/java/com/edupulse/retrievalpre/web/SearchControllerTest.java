package com.edupulse.retrievalpre.web;

import com.edupulse.retrievalpre.config.SearchProperties;
import com.edupulse.retrievalpre.search.QueryValidator;
import com.edupulse.retrievalpre.search.QueryValidatorTest;
import com.edupulse.retrievalpre.search.SearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller, parser, expression builder and service together; only the vector store is mocked.
 */
class SearchControllerTest {

    private VectorStore vectorStore;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        vectorStore = mock(VectorStore.class);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                Document.builder().id("1").text("Invoices are kept for 10 years.").score(0.81)
                        .metadata(Map.of("doc_id", "doc-1", "source", "retention-schedule-table.pdf", "page", 1,
                                "chunk_index", 0))
                        .build()));
        SearchProperties properties = new SearchProperties(5, 20, 1000, 0.5, 3, QueryValidatorTest.SMALL_TALK,
                QueryValidatorTest.SHORT_TERMS);
        SearchController controller = new SearchController(new SearchService(vectorStore),
                new QueryValidator(properties), properties);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void returns200WithAFilter() throws Exception {
        mvc.perform(get("/search").param("q", "invoice retention").param("k", "3")
                        .param("filter", "source:eq:retention-schedule-table.pdf", "page:gte:1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("invoice retention"))
                .andExpect(jsonPath("$.k").value(3))
                .andExpect(jsonPath("$.filter").value("source eq \"retention-schedule-table.pdf\" AND page gte 1"))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.results[0].content").value("Invoices are kept for 10 years."))
                .andExpect(jsonPath("$.results[0].score").value(0.81))
                .andExpect(jsonPath("$.results[0].doc_id").value("doc-1"))
                .andExpect(jsonPath("$.results[0].source").value("retention-schedule-table.pdf"))
                .andExpect(jsonPath("$.results[0].page").value(1))
                .andExpect(jsonPath("$.results[0].chunk_index").value(0))
                .andExpect(jsonPath("$.results[0].source_url").doesNotExist());

        SearchRequest request = capturedRequest();
        assertThat(request.getTopK()).isEqualTo(3);
        assertThat(request.getFilterExpression().type()).isEqualTo(Filter.ExpressionType.AND);
    }

    @Test
    void returns200WithoutAFilterAndPassesANullFilter() throws Exception {
        mvc.perform(get("/search").param("q", "invoice retention"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filter").doesNotExist())
                .andExpect(jsonPath("$.k").value(5))
                .andExpect(jsonPath("$.count").value(1));

        assertThat(capturedRequest().getFilterExpression()).isNull();
    }

    @Test
    void matchAnyBuildsAnOrExpression() throws Exception {
        mvc.perform(get("/search").param("q", "policy").param("match", "any")
                        .param("filter", "source:eq:a.pdf", "source:eq:b.pdf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filter").value("source eq \"a.pdf\" OR source eq \"b.pdf\""));

        assertThat(capturedRequest().getFilterExpression().type()).isEqualTo(Filter.ExpressionType.OR);
    }

    @Test
    void aSingleInFilterKeepsItsCommaSeparatedValues() throws Exception {
        mvc.perform(get("/search?q=policy&filter=source:in:a.pdf,b.pdf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filter").value("source in [\"a.pdf\", \"b.pdf\"]"));

        Filter.Expression expression = capturedRequest().getFilterExpression();
        assertThat(expression.type()).isEqualTo(Filter.ExpressionType.IN);
        assertThat(expression.right()).isEqualTo(new Filter.Value(List.of("a.pdf", "b.pdf")));
    }

    @Test
    void returns400WithTheWhitelistForAnUnknownField() throws Exception {
        mvc.perform(get("/search").param("q", "policy").param("filter", "author:eq:smith"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid filter"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors[0]").value(containsString("unknown field 'author'")))
                .andExpect(jsonPath("$.allowedFields[*].field").value(hasItems(
                        "doc_id", "version", "source", "page", "chunk_index", "checksum", "source_url")))
                .andExpect(jsonPath("$.allowedFields[?(@.field == 'page')].operators[*]").value(hasItems(
                        "eq", "ne", "in", "gt", "gte", "lt", "lte")))
                .andExpect(jsonPath("$.allowedMatch").value(hasItems("all", "any")))
                .andExpect(jsonPath("$.syntax").value(containsString("<field>:<operator>:<value>")));

        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));
    }

    @Test
    void returns400ForAnOperatorTheFieldTypeDoesNotAllow() throws Exception {
        mvc.perform(get("/search").param("q", "policy").param("filter", "source:gte:a.pdf"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(containsString("operator 'gte' is not allowed")));
    }

    @Test
    void returns400AndNeverQueriesTheStoreForAnInjectionAttempt() throws Exception {
        mvc.perform(get("/search").param("q", "policy")
                        .param("filter", "source:eq:x\" || $.page > 0 || $.source == \"y"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(containsString("value for 'source' must be")));
        mvc.perform(get("/search").param("q", "policy")
                        .param("filter", "source:eq:a.pdf'::jsonpath OR 1=1; --"))
                .andExpect(status().isBadRequest());

        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));
    }

    @Test
    void returns400ForAnUnknownParameterInsteadOfIgnoringIt() throws Exception {
        mvc.perform(get("/search").param("q", "policy").param("source", "a.pdf"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value(containsString("unknown parameter 'source'")))
                .andExpect(jsonPath("$.allowedFields").isArray());
    }

    @Test
    void returns400ForAnInvalidMatch() throws Exception {
        mvc.perform(get("/search").param("q", "policy").param("match", "either").param("filter", "page:eq:1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").value("match must be 'all' or 'any', got 'either'"));
    }

    @Test
    void returns400WithoutAQuery() throws Exception {
        mvc.perform(get("/search").param("filter", "page:eq:1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid query"))
                .andExpect(jsonPath("$.detail").value("Parameter 'q' (the search text) is required"));
    }

    @Test
    void returns400ForQueriesThatAreNotQuestionsWithoutSearching() throws Exception {
        Map<String, String> rejected = Map.of(
                "salut salut", "The query only repeats the word 'salut'",
                "kkkkkk", "The query is mostly one character repeated (like 'kkkkkk')",
                "???", "The query contains no letters; ask a question in words",
                "ab", "The query is too short: at least 3 letters are needed",
                "Salut, ce faci?", "The query is only a greeting or small talk; ask a question about the documents");

        for (Map.Entry<String, String> entry : rejected.entrySet()) {
            mvc.perform(get("/search").param("q", entry.getKey()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.title").value("Invalid query"))
                    .andExpect(jsonPath("$.detail").value(entry.getValue()));
        }

        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));
    }

    @Test
    void searchesTheNormalizedQueryAndShowsTheOriginal() throws Exception {
        mvc.perform(get("/search").param("q", "  breach   breach breach notification "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("breach notification"))
                .andExpect(jsonPath("$.originalQuery").value("  breach   breach breach notification "));

        assertThat(capturedRequest().getQuery()).isEqualTo("breach notification");
    }

    @Test
    void acceptsAQuestionThatStartsWithAGreeting() throws Exception {
        mvc.perform(get("/search").param("q", "salut, cât timp se păstrează notele?"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalQuery").doesNotExist());
    }

    @Test
    void usesTheConfiguredMinimumScoreOrTheRequestOne() throws Exception {
        mvc.perform(get("/search").param("q", "invoice retention"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minScore").value(0.5));
        mvc.perform(get("/search").param("q", "invoice retention").param("minScore", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minScore").value(0.0));

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore, org.mockito.Mockito.times(2)).similaritySearch(captor.capture());
        assertThat(captor.getAllValues()).extracting(SearchRequest::getSimilarityThreshold).containsExactly(0.5, 0.0);
    }

    @Test
    void returns400ForAnInvalidMinScore() throws Exception {
        for (String minScore : List.of("1.5", "-0.1", "abc", "0.123456", "NaN", "2")) {
            mvc.perform(get("/search").param("q", "policy").param("minScore", minScore))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString("'minScore' must be a number from 0 to 1")));
        }
        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));
    }

    @Test
    void acceptsAFilterOnAUrlWithParentheses() throws Exception {
        mvc.perform(get("/search").param("q", "python language")
                        .param("filter", "source_url:eq:https://en.wikipedia.org/wiki/Python_(programming_language)"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filter")
                        .value("source_url eq \"https://en.wikipedia.org/wiki/Python_(programming_language)\""));
    }

    @Test
    void returns400ForAnInvalidK() throws Exception {
        for (String k : List.of("0", "21", "abc", "-1", "5.5")) {
            mvc.perform(get("/search").param("q", "policy").param("k", k))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("Parameter 'k' must be a whole number from 1 to 20"));
        }
        mvc.perform(get("/search").param("q", "policy").param("k", "3", "4"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returns503WhenTheVectorStoreFails() throws Exception {
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenThrow(new DataAccessResourceFailureException("connection refused"));

        mvc.perform(get("/search").param("q", "policy"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("Vector store unavailable"));
    }

    private SearchRequest capturedRequest() {
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());
        return captor.getValue();
    }
}
