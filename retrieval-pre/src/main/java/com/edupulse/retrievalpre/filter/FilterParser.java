package com.edupulse.retrievalpre.filter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Parses the filter parameters of a search request into a validated {@link SearchFilter}.
 * <p>
 * Syntax: each {@code filter} parameter is {@code <field>:<operator>:<value>}, e.g.
 * {@code source:eq:a.pdf} or {@code page:gte:2}; for {@code in} the value is a comma-separated
 * list ({@code source:in:a.pdf,b.pdf}). Only the first two colons separate the parts, so a URL
 * value may contain colons. {@code match=all} (default) joins the conditions with AND,
 * {@code match=any} with OR.
 * <p>
 * Only whitelisted fields ({@link FilterField}) and the operators of their type are accepted, and
 * every value is checked and converted to its type. All problems are collected and reported
 * together in an {@link InvalidFilterException}.
 */
public final class FilterParser {

    public static final int MAX_FILTERS = 10;
    public static final int MAX_IN_VALUES = 20;
    /** Longest accepted {@code filter} parameter, checked before anything else is done with it. */
    public static final int MAX_FILTER_LENGTH = 2000;

    public static final String SYNTAX =
            "filter=<field>:<operator>:<value> (repeatable; for 'in' separate values with ','), match=all|any";

    private static final int SHOWN_LENGTH = 60;

    private FilterParser() {
    }

    /**
     * @param rawFilters values of the {@code filter} parameters, possibly empty
     * @param rawMatch   value of the {@code match} parameter, or {@code null} for the default (all)
     * @return the validated filter, or {@code null} when there is no filter parameter
     * @throws InvalidFilterException when any parameter is invalid
     */
    public static SearchFilter parse(List<String> rawFilters, String rawMatch) {
        List<String> filters = rawFilters == null ? List.of() : rawFilters;
        List<String> rejected = new ArrayList<>(filters);
        List<String> errors = new ArrayList<>();

        MatchMode match = MatchMode.ALL;
        if (rawMatch != null) {
            Optional<MatchMode> parsed = MatchMode.fromToken(rawMatch);
            if (parsed.isPresent()) {
                match = parsed.get();
            } else {
                errors.add("match must be 'all' or 'any', got '" + shorten(rawMatch) + "'");
                rejected.add("match=" + rawMatch);
            }
        }
        if (filters.size() > MAX_FILTERS) {
            errors.add("at most " + MAX_FILTERS + " filters are allowed, got " + filters.size());
            throw new InvalidFilterException(errors, rejected);
        }

        List<FieldCondition> conditions = new ArrayList<>();
        for (String raw : filters) {
            parseCondition(raw, errors).ifPresent(conditions::add);
        }
        if (!errors.isEmpty()) {
            throw new InvalidFilterException(errors, rejected);
        }
        return conditions.isEmpty() ? null : new SearchFilter(match, conditions);
    }

    private static Optional<FieldCondition> parseCondition(String raw, List<String> errors) {
        if (raw == null || raw.isEmpty()) {
            errors.add("empty filter; expected <field>:<operator>:<value>");
            return Optional.empty();
        }
        String label = "filter '" + shorten(raw) + "': ";
        if (raw.length() > MAX_FILTER_LENGTH) {
            errors.add(label + "longer than " + MAX_FILTER_LENGTH + " characters");
            return Optional.empty();
        }
        String[] parts = raw.split(":", 3);
        if (parts.length < 3 || parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty()) {
            errors.add(label + "expected <field>:<operator>:<value>");
            return Optional.empty();
        }

        Optional<FilterField> field = FilterField.fromKey(parts[0]);
        if (field.isEmpty()) {
            errors.add(label + "unknown field '" + shorten(parts[0]) + "'; allowed fields: " + fieldNames());
            return Optional.empty();
        }
        Optional<FilterOperator> operator = FilterOperator.fromToken(parts[1]);
        if (operator.isEmpty()) {
            errors.add(label + "unknown operator '" + shorten(parts[1]) + "'; operators for "
                    + field.get().type().label() + " field '" + field.get().key() + "': " + operatorNames(field.get()));
            return Optional.empty();
        }
        if (!field.get().type().allows(operator.get())) {
            errors.add(label + "operator '" + operator.get().token() + "' is not allowed for "
                    + field.get().type().label() + " field '" + field.get().key() + "'; allowed: "
                    + operatorNames(field.get()));
            return Optional.empty();
        }

        List<String> rawValues = operator.get() == FilterOperator.IN
                ? Arrays.asList(parts[2].split(",", -1))
                : List.of(parts[2]);
        if (rawValues.size() > MAX_IN_VALUES) {
            errors.add(label + "'in' accepts at most " + MAX_IN_VALUES + " values, got " + rawValues.size());
            return Optional.empty();
        }
        List<Object> values = new ArrayList<>();
        boolean valid = true;
        for (String rawValue : rawValues) {
            try {
                values.add(field.get().parseValue(rawValue));
            } catch (IllegalArgumentException e) {
                errors.add(label + e.getMessage());
                valid = false;
            }
        }
        return valid ? Optional.of(new FieldCondition(field.get(), operator.get(), values)) : Optional.empty();
    }

    private static String fieldNames() {
        return Arrays.stream(FilterField.values()).map(FilterField::key).collect(Collectors.joining(", "));
    }

    private static String operatorNames(FilterField field) {
        return field.type().operators().stream().map(FilterOperator::token).collect(Collectors.joining(", "));
    }

    /** Echoes user input back shortened and without control characters. */
    private static String shorten(String raw) {
        String clean = raw.replaceAll("\\p{Cntrl}", "?");
        return clean.length() > SHOWN_LENGTH ? clean.substring(0, SHOWN_LENGTH) + "..." : clean;
    }
}
