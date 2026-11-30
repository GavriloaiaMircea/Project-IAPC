package com.edupulse.retrievalpost.web;

import com.edupulse.retrievalpost.candidates.RetrievalPreRejectedException;
import com.edupulse.retrievalpost.candidates.RetrievalPreUnavailableException;
import com.edupulse.retrievalpost.support.LogText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/**
 * Maps errors to RFC 9457 problem responses. A reranker failure is not an error here: the
 * service falls back to the original order and answers 200.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** retrieval-pre's 400 (invalid query or filter), passed on with the same title, detail and fields. */
    @ExceptionHandler(RetrievalPreRejectedException.class)
    public ProblemDetail rejectedByRetrievalPre(RetrievalPreRejectedException e) {
        log.warn("retrieval-pre rejected the request ({}): {}", e.getProblem().getStatus(), LogText.of(e.getMessage()));
        return e.getProblem();
    }

    /** Without candidates there is nothing to rerank. */
    @ExceptionHandler(RetrievalPreUnavailableException.class)
    public ProblemDetail retrievalPreUnavailable(RetrievalPreUnavailableException e) {
        log.error("Candidate search failed: {}", e.getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Retrieval unavailable",
                "The candidates could not be retrieved: " + e.getMessage()
                        + "; check that retrieval-pre is running (port 8083 by default)");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail badRequest(ResponseStatusException e) {
        log.warn("Rejected request: {}", e.getReason());
        return problem(HttpStatus.valueOf(e.getStatusCode().value()), "Invalid request", e.getReason());
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
