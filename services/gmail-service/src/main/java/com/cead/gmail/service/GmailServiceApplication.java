package com.cead.gmail.service;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Root Spring bootstrap for {@code com.cead.gmail} (this package) + {@code com.cead.platform}
 * (via {@link com.cead.gmail.lambda.GmailLambdaContext}'s narrowed component scan). No embedded
 * web server: every entry point is a Lambda handler in {@link com.cead.gmail.lambda}.
 */
@SpringBootApplication(scanBasePackages = "com.cead.gmail")
public class GmailServiceApplication {}
