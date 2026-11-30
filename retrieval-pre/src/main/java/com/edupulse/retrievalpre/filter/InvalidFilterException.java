package com.edupulse.retrievalpre.filter;

import java.util.List;

/**
 * The filter parameters were rejected. Carries every problem found, so the client can fix them
 * all at once; mapped to 400 with the whitelist of fields and operators.
 */
public class InvalidFilterException extends RuntimeException {

    private final List<String> errors;
    private final List<String> rejected;

    /**
     * @param errors   messages for the client
     * @param rejected raw parameters that were rejected, for the log only
     */
    public InvalidFilterException(List<String> errors, List<String> rejected) {
        super(String.join("; ", errors));
        this.errors = List.copyOf(errors);
        this.rejected = List.copyOf(rejected);
    }

    public List<String> getErrors() {
        return errors;
    }

    public List<String> getRejected() {
        return rejected;
    }
}
