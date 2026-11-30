package com.edupulse.retrievalpre.filter;

import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.Filter.ExpressionType;
import org.springframework.ai.vectorstore.filter.Filter.Key;
import org.springframework.ai.vectorstore.filter.Filter.Value;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.ai.vectorstore.pgvector.PgVectorFilterExpressionConverter;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FilterExpressionsTest {

    private final PgVectorFilterExpressionConverter pgvector = new PgVectorFilterExpressionConverter();

    @Test
    void noFilterGivesNoExpression() {
        assertThat(FilterExpressions.toExpression(null)).isNull();
    }

    @Test
    void singleConditionBecomesOneComparison() {
        Filter.Expression expression = FilterExpressions.toExpression(filter(MatchMode.ALL, "source:eq:a.pdf"));

        assertThat(expression).isEqualTo(
                new Filter.Expression(ExpressionType.EQ, new Key("source"), new Value("a.pdf")));
    }

    @Test
    void matchAllJoinsConditionsWithAnd() {
        Filter.Expression expression = FilterExpressions.toExpression(
                filter(MatchMode.ALL, "source:eq:a.pdf", "page:gte:2", "chunk_index:lt:10"));

        Filter.Expression source = new Filter.Expression(ExpressionType.EQ, new Key("source"), new Value("a.pdf"));
        Filter.Expression page = new Filter.Expression(ExpressionType.GTE, new Key("page"), new Value(2));
        Filter.Expression chunk = new Filter.Expression(ExpressionType.LT, new Key("chunk_index"), new Value(10));
        assertThat(expression).isEqualTo(new Filter.Expression(ExpressionType.AND,
                new Filter.Expression(ExpressionType.AND, source, page), chunk));
    }

    @Test
    void matchAnyJoinsConditionsWithOr() {
        Filter.Expression expression = FilterExpressions.toExpression(
                filter(MatchMode.ANY, "source:eq:a.pdf", "source:eq:b.pdf"));

        assertThat(expression.type()).isEqualTo(ExpressionType.OR);
        assertThat(expression.left()).isEqualTo(
                new Filter.Expression(ExpressionType.EQ, new Key("source"), new Value("a.pdf")));
        assertThat(expression.right()).isEqualTo(
                new Filter.Expression(ExpressionType.EQ, new Key("source"), new Value("b.pdf")));
    }

    @Test
    void inKeepsTheTypedValues() {
        Filter.Expression expression = FilterExpressions.toExpression(filter(MatchMode.ALL, "page:in:1,2", "version:ne:3"));

        Filter.Expression in = (Filter.Expression) expression.left();
        assertThat(in.type()).isEqualTo(ExpressionType.IN);
        assertThat(in.right()).isEqualTo(new Value(List.of(1, 2)));
        assertThat(((Filter.Expression) expression.right()).type()).isEqualTo(ExpressionType.NE);
    }

    @Test
    void pgvectorTurnsAndIntoAJsonPath() {
        String sql = pgvector.convertExpression(FilterExpressions.toExpression(
                filter(MatchMode.ALL, "source:eq:retention-schedule-table.pdf", "page:gte:2")));

        assertThat(sql).isEqualTo(
                "metadata::jsonb @@ '$.\"source\" == \"retention-schedule-table.pdf\" && $.\"page\" >= 2'::jsonpath");
    }

    @Test
    void pgvectorTurnsOrAndInIntoAJsonPath() {
        String sql = pgvector.convertExpression(FilterExpressions.toExpression(
                filter(MatchMode.ANY, "source:in:a.pdf,b.pdf", "page:lte:1")));

        assertThat(sql).isEqualTo("metadata::jsonb @@ '($.\"source\" == \"a.pdf\" || $.\"source\" == \"b.pdf\")"
                + " || $.\"page\" <= 1'::jsonpath");
    }

    /**
     * Second line of defence, documenting Spring AI 2.0.1: even a value that skipped our whitelist
     * stays inside its literal. Jackson escapes {@code "} and {@code \} for the JSON path string,
     * and {@code '} is doubled for the SQL string, so neither literal can be closed early.
     */
    @Test
    void pgvectorKeepsHostileValuesInsideTheLiterals() {
        FilterExpressionBuilder b = new FilterExpressionBuilder();

        String jsonPathBreakout = pgvector.convertExpression(
                b.eq("source", "x\" || $.page > 0 || $.source == \"y").build());
        assertThat(jsonPathBreakout).isEqualTo(
                "metadata::jsonb @@ '$.\"source\" == \"x\\\" || $.page > 0 || $.source == \\\"y\"'::jsonpath");

        String sqlBreakout = pgvector.convertExpression(
                b.eq("source", "a.pdf'::jsonpath OR 1=1; DROP TABLE vector_store; --").build());
        assertThat(sqlBreakout).isEqualTo(
                "metadata::jsonb @@ '$.\"source\" == \"a.pdf''::jsonpath OR 1=1; DROP TABLE vector_store; --\"'::jsonpath");
    }

    /** The widest value the whitelist accepts still ends up as one JSON path string literal. */
    @Test
    void pgvectorKeepsAPermissiveUrlInsideItsLiteral() {
        String url = "https://en.wikipedia.org/wiki/Python_(programming_language)?a=1;b=*,!@x#top";

        String sql = pgvector.convertExpression(FilterExpressions.toExpression(
                filter(MatchMode.ALL, "source_url:eq:" + url)));

        assertThat(sql).isEqualTo("metadata::jsonb @@ '$.\"source_url\" == \"" + url + "\"'::jsonpath");
    }

    private static SearchFilter filter(MatchMode match, String... raw) {
        return FilterParser.parse(List.of(raw), match.token());
    }
}
