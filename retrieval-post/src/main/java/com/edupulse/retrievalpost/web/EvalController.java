package com.edupulse.retrievalpost.web;

import com.edupulse.retrievalpost.config.RerankProperties;
import com.edupulse.retrievalpost.eval.EvalReport;
import com.edupulse.retrievalpost.eval.GoldenSetEvaluator;
import com.edupulse.retrievalpost.eval.GoldenSetLoader;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * {@code POST /eval?n=20}: runs the golden set without and with reranking and returns MRR@k,
 * recall@k and latency percentiles (needs retrieval-pre and the reranker running). Takes about a
 * minute for 30 questions on CPU.
 */
@RestController
public class EvalController {

    private final GoldenSetEvaluator evaluator;
    private final GoldenSetLoader loader;
    private final RerankProperties properties;

    public EvalController(GoldenSetEvaluator evaluator, GoldenSetLoader loader, RerankProperties properties) {
        this.evaluator = evaluator;
        this.loader = loader;
        this.properties = properties;
    }

    @PostMapping("/eval")
    public EvalReport evaluate(@RequestParam(required = false) Integer n) {
        int candidates = n == null ? properties.defaultCandidates() : n;
        if (candidates < 1 || candidates > properties.maxCandidates()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Parameter 'n' must be a whole number from 1 to " + properties.maxCandidates());
        }
        return evaluator.evaluate(loader.load(), candidates);
    }
}
