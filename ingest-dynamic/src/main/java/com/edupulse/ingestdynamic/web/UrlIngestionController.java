package com.edupulse.ingestdynamic.web;

import com.edupulse.ingestcommon.document.IngestionResult;
import com.edupulse.ingestdynamic.ingest.UrlIngestionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/ingest")
public class UrlIngestionController {

    static final int MAX_BATCH_SIZE = 50;

    private final UrlIngestionService ingestionService;

    public UrlIngestionController(UrlIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    /** Ingest one URL. 201 when it was ingested, 200 when it was already there unchanged. */
    @PostMapping("/url")
    public ResponseEntity<IngestionResult> ingestUrl(@RequestBody UrlRequest request) {
        IngestionResult result = ingestionService.ingest(request.url());
        HttpStatus status = result.status() == IngestionResult.Status.INGESTED ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result);
    }

    /** Ingest a batch of URLs; failed sources are reported as FAILED and do not stop the others. */
    @PostMapping("/urls")
    public List<IngestionResult> ingestUrls(@RequestBody BatchRequest request) {
        if (request.urls() == null || request.urls().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Send at least one URL in 'urls'");
        }
        if (request.urls().size() > MAX_BATCH_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "At most " + MAX_BATCH_SIZE + " URLs per batch, got " + request.urls().size());
        }
        return ingestionService.ingestAll(request.urls());
    }

    /** Body of {@code POST /ingest/url}. */
    public record UrlRequest(String url) {
    }

    /** Body of {@code POST /ingest/urls}. */
    public record BatchRequest(List<String> urls) {
    }
}
