package com.logmate.security;

/**
 * Answers one question: "whose data may this request touch?"
 *
 * Everything that reads or changes private data asks here for the user id.
 * It must never take the id from the URL, the request body or Claude's input,
 * because the caller controls those and could simply type someone else's id.
 */
public interface CurrentUser {

    /** The id of the user this request belongs to. */
    Long id();
}
