package com.edupulse.retrievalpre.filter;

import java.util.List;
import java.util.stream.Collectors;

/**
 * One validated condition, e.g. {@code page gte 2}. Values are already typed: {@link String} for
 * string fields, {@link Integer} for number fields. {@code in} has one or more values, every
 * other operator exactly one.
 */
public record FieldCondition(FilterField field, FilterOperator operator, List<Object> values) {

    public FieldCondition {
        if (!field.type().allows(operator)) {
            throw new IllegalArgumentException(operator.token() + " is not allowed for " + field.key());
        }
        values = List.copyOf(values);
        if (values.isEmpty() || (operator != FilterOperator.IN && values.size() != 1)) {
            throw new IllegalArgumentException("wrong number of values for " + operator.token());
        }
    }

    public static FieldCondition of(FilterField field, FilterOperator operator, Object value) {
        return new FieldCondition(field, operator, List.of(value));
    }

    /** The single value of a non-{@code in} condition. */
    public Object value() {
        return values.getFirst();
    }

    /** E.g. {@code page gte 2} or {@code source in ["a.pdf", "b.pdf"]}. */
    @Override
    public String toString() {
        String shown = operator == FilterOperator.IN
                ? values.stream().map(FieldCondition::show).collect(Collectors.joining(", ", "[", "]"))
                : show(value());
        return field.key() + " " + operator.token() + " " + shown;
    }

    private static String show(Object value) {
        return value instanceof String text ? "\"" + text + "\"" : String.valueOf(value);
    }
}
