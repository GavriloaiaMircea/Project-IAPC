package com.edupulse.retrievalpost.candidates;

import org.springframework.http.ProblemDetail;

/**
 * retrieval-pre refused the request (4xx, e.g. an invalid query or filter). The problem is passed
 * on to the client unchanged, so it sees the same errors and whitelist as with retrieval-pre.
 */
public class RetrievalPreRejectedException extends RuntimeException {

    private final transient ProblemDetail problem;

    public RetrievalPreRejectedException(ProblemDetail problem) {
        super(problem.getTitle() + ": " + problem.getDetail());
        this.problem = problem;
    }

    public ProblemDetail getProblem() {
        return problem;
    }
}
