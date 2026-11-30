package com.edupulse.retrievalpre.web;

import com.edupulse.retrievalpre.filter.FilterField;
import com.edupulse.retrievalpre.filter.FilterParser;
import com.edupulse.retrievalpre.filter.InvalidFilterException;
import com.edupulse.retrievalpre.filter.MatchMode;
import com.edupulse.retrievalpre.search.InvalidQueryException;
import com.edupulse.retrievalpre.search.LogText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;

/**
 * Maps search errors to RFC 9457 problem responses.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** 400 with every problem found, the whitelist of fields and operators, and the syntax. */
    @ExceptionHandler(InvalidFilterException.class)
    public ProblemDetail invalidFilter(InvalidFilterException e) {
        log.warn("Rejected filter {}: {}", LogText.of(e.getRejected()), LogText.of(e.getErrors()));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Invalid filter", e.getMessage());
        problem.setProperty("errors", e.getErrors());
        problem.setProperty("allowedFields", FilterField.whitelist());
        problem.setProperty("allowedMatch", Arrays.stream(MatchMode.values()).map(MatchMode::token).toList());
        problem.setProperty("syntax", FilterParser.SYNTAX);
        return problem;
    }

    /** 400 for a query that cannot be a real question; nothing was embedded or searched. */
    @ExceptionHandler(InvalidQueryException.class)
    public ProblemDetail invalidQuery(InvalidQueryException e) {
        log.warn("Rejected query \"{}\": {}", LogText.of(e.getQuery()), e.getMessage());
        return problem(HttpStatus.BAD_REQUEST, "Invalid query", e.getMessage());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail badRequest(ResponseStatusException e) {
        log.warn("Rejected search request: {}", e.getReason());
        return problem(HttpStatus.valueOf(e.getStatusCode().value()), "Invalid request", e.getReason());
    }

    /** Database down, or the table missing because nothing was ingested yet. */
    @ExceptionHandler(DataAccessException.class)
    public ProblemDetail vectorStoreFailed(DataAccessException e) {
        log.error("Vector store query failed: {}", e.getMostSpecificCause().getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Vector store unavailable",
                "The vector store could not be queried; check the database and that ingest-static created the table");
    }

    /** The embedding model (Ollama) could not be reached to embed the query. */
    @ExceptionHandler(ResourceAccessException.class)
    public ProblemDetail embeddingFailed(ResourceAccessException e) {
        log.error("Embedding model unavailable: {}", e.getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Embedding model unavailable",
                "The query could not be embedded; check that Ollama is running");
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
