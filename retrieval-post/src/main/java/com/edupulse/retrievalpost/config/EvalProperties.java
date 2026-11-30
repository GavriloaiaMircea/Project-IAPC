package com.edupulse.retrievalpost.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Settings of the golden-set evaluation, bound from {@code app.eval.*}.
 *
 * @param goldenSet location of the golden set (Spring resource, e.g. {@code classpath:eval/golden-set.json})
 * @param cutoffs   values of k for MRR@k and recall@k, e.g. 3 and 5
 */
@ConfigurationProperties("app.eval")
public record EvalProperties(String goldenSet, List<Integer> cutoffs) {

    public EvalProperties {
        if (goldenSet == null || goldenSet.isBlank()) {
            throw new IllegalArgumentException("app.eval.golden-set is required");
        }
        cutoffs = cutoffs == null || cutoffs.isEmpty() ? List.of(5) : cutoffs.stream().sorted().distinct().toList();
        if (cutoffs.getFirst() < 1) {
            throw new IllegalArgumentException("app.eval.cutoffs must be at least 1");
        }
    }
}
