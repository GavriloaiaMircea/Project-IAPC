package com.edupulse.retrievalpre.filter;

import java.util.List;

import static com.edupulse.retrievalpre.filter.FilterOperator.EQ;
import static com.edupulse.retrievalpre.filter.FilterOperator.GT;
import static com.edupulse.retrievalpre.filter.FilterOperator.GTE;
import static com.edupulse.retrievalpre.filter.FilterOperator.IN;
import static com.edupulse.retrievalpre.filter.FilterOperator.LT;
import static com.edupulse.retrievalpre.filter.FilterOperator.LTE;
import static com.edupulse.retrievalpre.filter.FilterOperator.NE;

/**
 * Type of a filterable metadata field and the operators it supports.
 * Range operators only make sense for numbers.
 */
public enum FieldType {

    STRING("string", List.of(EQ, NE, IN)),
    NUMBER("number", List.of(EQ, NE, IN, GT, GTE, LT, LTE));

    private final String label;
    private final List<FilterOperator> operators;

    FieldType(String label, List<FilterOperator> operators) {
        this.label = label;
        this.operators = operators;
    }

    public String label() {
        return label;
    }

    public List<FilterOperator> operators() {
        return operators;
    }

    public boolean allows(FilterOperator operator) {
        return operators.contains(operator);
    }
}
