package com.edupulse.retrievalpre.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Settings for the search endpoint, bound from {@code app.search.*} in application.yaml.
 *
 * @param defaultTopK     number of chunks returned when {@code k} is not given
 * @param maxTopK         largest accepted {@code k}
 * @param maxQueryLength  longest accepted query text, in characters
 * @param minScore        minimum similarity (0 to 1) a chunk needs to be returned; 0 keeps every chunk
 * @param minQueryLetters letters a query needs after normalization
 * @param smallTalk       greetings and small-talk words or phrases; a query made only of these is
 *                        rejected (matched without case and diacritics)
 * @param shortTerms      acronyms accepted although they have fewer than {@code minQueryLetters}
 *                        letters (e.g. AI, HR); a query made only of these passes the length rule
 */
@ConfigurationProperties("app.search")
public record SearchProperties(int defaultTopK, int maxTopK, int maxQueryLength, double minScore,
                               int minQueryLetters, List<String> smallTalk, List<String> shortTerms) {

    public SearchProperties {
        if (maxTopK < 1 || defaultTopK < 1 || defaultTopK > maxTopK) {
            throw new IllegalArgumentException("app.search: need 1 <= default-top-k <= max-top-k");
        }
        if (minScore < 0 || minScore > 1) {
            throw new IllegalArgumentException("app.search.min-score must be between 0 and 1, got " + minScore);
        }
        if (minQueryLetters < 1) {
            throw new IllegalArgumentException("app.search.min-query-letters must be at least 1");
        }
        smallTalk = smallTalk == null ? List.of() : List.copyOf(smallTalk);
        shortTerms = shortTerms == null ? List.of() : List.copyOf(shortTerms);
    }
}
