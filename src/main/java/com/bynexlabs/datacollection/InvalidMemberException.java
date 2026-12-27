package com.bynexlabs.datacollection;

/** The answers can't be saved. The message is shown to the person who typed them. */
class InvalidMemberException extends RuntimeException {
    InvalidMemberException(String message) {
        super(message);
    }
}
