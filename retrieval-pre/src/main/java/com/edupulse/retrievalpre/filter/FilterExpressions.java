package com.edupulse.retrievalpre.filter;

import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder.Op;

/**
 * Builds the Spring AI {@link Filter.Expression} from a validated {@link SearchFilter}.
 * <p>
 * The expression is built with {@link FilterExpressionBuilder} from typed keys and values; no
 * text filter is parsed and no strings are concatenated. Keys come from the whitelist enum, never
 * from the request. The pgvector store then turns the expression into a JSON path, writing each
 * value as a JSON literal.
 */
public final class FilterExpressions {

    private FilterExpressions() {
    }

    /** @return the expression, or {@code null} for no filter (the standard, unfiltered search) */
    public static Filter.Expression toExpression(SearchFilter filter) {
        if (filter == null) {
            return null;
        }
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        Op combined = null;
        for (FieldCondition condition : filter.conditions()) {
            Op op = toOp(b, condition);
            if (combined == null) {
                combined = op;
            } else if (filter.match() == MatchMode.ALL) {
                combined = b.and(combined, op);
            } else {
                combined = b.or(combined, op);
            }
        }
        return combined.build();
    }

    private static Op toOp(FilterExpressionBuilder b, FieldCondition condition) {
        String key = condition.field().key();
        return switch (condition.operator()) {
            case EQ -> b.eq(key, condition.value());
            case NE -> b.ne(key, condition.value());
            case GT -> b.gt(key, condition.value());
            case GTE -> b.gte(key, condition.value());
            case LT -> b.lt(key, condition.value());
            case LTE -> b.lte(key, condition.value());
            case IN -> b.in(key, condition.values());
        };
    }
}
