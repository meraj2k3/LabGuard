package com.labguard.exception;

/**
 * Thrown when a QC reading or specification boundary fails input validation
 * (e.g., null reading, blank test name, missing values, or minSpec &gt; maxSpec).
 */
public class InvalidSpecException extends RuntimeException {

    public InvalidSpecException(String message) {
        super(message);
    }
}
