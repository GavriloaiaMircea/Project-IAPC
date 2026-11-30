package com.edupulse.retrievalpre.search;

/**
 * A query that passed {@link QueryValidator}.
 *
 * @param text     normalized text, used for the search
 * @param original text as it was received
 */
public record SearchQuery(String text, String original) {

    /** @return the original text when normalization changed it, otherwise {@code null} */
    public String originalIfChanged() {
        return text.equals(original) ? null : original;
    }
}
