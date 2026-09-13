package com.cead.gmail.application;

/** {@code state} is opaque to the caller - it only ever needs to be echoed back by Google's redirect, never inspected. */
public record ConnectGmailAccountResult(String authorizationUrl, String state) {}
