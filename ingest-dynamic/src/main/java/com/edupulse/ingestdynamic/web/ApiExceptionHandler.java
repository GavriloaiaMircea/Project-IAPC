package com.edupulse.ingestdynamic.web;

import com.edupulse.ingestcommon.document.DocumentConflictException;
import com.edupulse.ingestcommon.document.InvalidDocumentException;
import com.edupulse.ingestdynamic.fetch.InvalidUrlException;
import com.edupulse.ingestdynamic.fetch.SourceFetchException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/**
 * Maps ingestion errors to RFC 9457 problem responses.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(InvalidUrlException.class)
    public ProblemDetail invalidUrl(InvalidUrlException e) {
        log.warn("Invalid URL: {}", e.getMessage());
        return problem(HttpStatus.BAD_REQUEST, "Invalid URL", e.getMessage());
    }

    @ExceptionHandler(SourceFetchException.class)
    public ProblemDetail fetchFailed(SourceFetchException e) {
        log.error("Fetch failed: {}", e.getMessage());
        return problem(HttpStatus.BAD_GATEWAY, "Source could not be fetched", e.getMessage());
    }

    @ExceptionHandler(InvalidDocumentException.class)
    public ProblemDetail invalidDocument(InvalidDocumentException e) {
        log.warn("Unusable content: {}", e.getMessage());
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Content cannot be ingested", e.getMessage());
    }

    @ExceptionHandler(DocumentConflictException.class)
    public ProblemDetail conflict(DocumentConflictException e) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, "Document already ingested", e.getMessage());
        problem.setProperty("docId", e.getDocId());
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail unreadableBody(HttpMessageNotReadableException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request body",
                "Send JSON like {\"url\": \"https://...\"} or {\"urls\": [\"https://...\"]}");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail badRequest(ResponseStatusException e) {
        return problem(HttpStatus.valueOf(e.getStatusCode().value()), "Invalid request", e.getReason());
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
