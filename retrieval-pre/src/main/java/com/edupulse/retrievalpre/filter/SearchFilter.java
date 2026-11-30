package com.edupulse.retrievalpre.filter;

import java.util.List;
import java.util.stream.Collectors;

/**
 * A validated metadata filter: one or more conditions joined by AND ({@link MatchMode#ALL}) or
 * OR ({@link MatchMode#ANY}). Only {@link FilterParser} builds it from request parameters; no
 * raw request string is kept.
 */
public record SearchFilter(MatchMode match, List<FieldCondition> conditions) {

    public SearchFilter {
        conditions = List.copyOf(conditions);
        if (conditions.isEmpty()) {
            throw new IllegalArgumentException("a filter needs at least one condition");
        }
    }

    /** E.g. {@code source eq "a.pdf" AND page gte 2}; used in logs and in the search response. */
    @Override
    public String toString() {
        return conditions.stream().map(FieldCondition::toString)
                .collect(Collectors.joining(" " + match.connective() + " "));
    }
}
