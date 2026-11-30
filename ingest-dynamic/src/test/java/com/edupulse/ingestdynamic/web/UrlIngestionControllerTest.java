package com.edupulse.ingestdynamic.web;

import com.edupulse.ingestcommon.document.DocumentConflictException;
import com.edupulse.ingestcommon.document.IngestionResult;
import com.edupulse.ingestcommon.document.InvalidDocumentException;
import com.edupulse.ingestdynamic.fetch.InvalidUrlException;
import com.edupulse.ingestdynamic.fetch.SourceFetchException;
import com.edupulse.ingestdynamic.ingest.UrlIngestionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UrlIngestionControllerTest {

    private static final String URL = "https://example.org/page";

    private UrlIngestionService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(UrlIngestionService.class);
        mvc = MockMvcBuilders.standaloneSetup(new UrlIngestionController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void returns201WhenTheUrlIsIngested() throws Exception {
        when(service.ingest(URL)).thenReturn(
                new IngestionResult("doc-1", URL, IngestionResult.Status.INGESTED, 7, "Ingested HTML with 1 page(s)"));

        mvc.perform(post("/ingest/url").contentType(MediaType.APPLICATION_JSON).content(json(URL)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.docId").value("doc-1"))
                .andExpect(jsonPath("$.status").value("INGESTED"))
                .andExpect(jsonPath("$.chunkCount").value(7));
    }

    @Test
    void returns200WhenTheUrlIsUnchanged() throws Exception {
        when(service.ingest(URL)).thenReturn(
                new IngestionResult("doc-1", URL, IngestionResult.Status.SKIPPED, 7, "unchanged"));

        mvc.perform(post("/ingest/url").contentType(MediaType.APPLICATION_JSON).content(json(URL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SKIPPED"));
    }

    @Test
    void returns400ForAnInvalidUrl() throws Exception {
        when(service.ingest(any())).thenThrow(new InvalidUrlException("Only http and https URLs are supported"));

        mvc.perform(post("/ingest/url").contentType(MediaType.APPLICATION_JSON).content(json("ftp://x")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Only http and https URLs are supported"));
    }

    @Test
    void returns502WhenTheSourceCannotBeFetched() throws Exception {
        when(service.ingest(any())).thenThrow(new SourceFetchException("HTTP 404 from " + URL));

        mvc.perform(post("/ingest/url").contentType(MediaType.APPLICATION_JSON).content(json(URL)))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("HTTP 404 from " + URL));
    }

    @Test
    void returns422WhenTheContentIsUnusable() throws Exception {
        when(service.ingest(any())).thenThrow(new InvalidDocumentException("No readable text at " + URL));

        mvc.perform(post("/ingest/url").contentType(MediaType.APPLICATION_JSON).content(json(URL)))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void returns409WhenTheContentChanged() throws Exception {
        when(service.ingest(any())).thenThrow(new DocumentConflictException("doc-1", URL));

        mvc.perform(post("/ingest/url").contentType(MediaType.APPLICATION_JSON).content(json(URL)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.docId").value("doc-1"));
    }

    @Test
    void returns400ForAMalformedBody() throws Exception {
        mvc.perform(post("/ingest/url").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void batchReturnsOneResultPerUrlIncludingFailures() throws Exception {
        when(service.ingestAll(anyList())).thenReturn(List.of(
                new IngestionResult("doc-1", URL, IngestionResult.Status.INGESTED, 3, "ok"),
                new IngestionResult("doc-2", "https://gone.example", IngestionResult.Status.FAILED, 0, "HTTP 404")));

        mvc.perform(post("/ingest/urls").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"urls\": [\"" + URL + "\", \"https://gone.example\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("INGESTED"))
                .andExpect(jsonPath("$[1].status").value("FAILED"))
                .andExpect(jsonPath("$[1].message").value("HTTP 404"));
    }

    @Test
    void batchRejectsAnEmptyOrTooLargeList() throws Exception {
        mvc.perform(post("/ingest/urls").contentType(MediaType.APPLICATION_JSON).content("{\"urls\": []}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Send at least one URL in 'urls'"));

        String tooMany = IntStream.rangeClosed(0, UrlIngestionController.MAX_BATCH_SIZE)
                .mapToObj(i -> "\"https://example.org/" + i + "\"")
                .collect(Collectors.joining(",", "{\"urls\": [", "]}"));
        mvc.perform(post("/ingest/urls").contentType(MediaType.APPLICATION_JSON).content(tooMany))
                .andExpect(status().isBadRequest());
    }

    private static String json(String url) {
        return "{\"url\": \"" + url + "\"}";
    }
}
