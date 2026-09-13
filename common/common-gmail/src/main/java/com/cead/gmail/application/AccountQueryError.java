package com.cead.gmail.application;

/** One connected account's failure during a multi-account list/search - the other accounts' results are still returned. */
public record AccountQueryError(String account, String errorCode, String message) {}
