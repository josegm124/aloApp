package com.cead.prospect.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Describes this API to its primary consumer, which is a language model rather than a person.
 *
 * <p>The top-level description is written as operating instructions: which operation answers which
 * kind of request, and how to read an error. An LLM planning a call reads this document and
 * nothing else, so anything it needs to decide correctly has to be stated here.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI mailchimpServiceOpenApi(@Value("${server.port:8080}") int port) {
        return new OpenAPI()
                .servers(
                        List.of(
                                new Server()
                                        .url("http://localhost:" + port)
                                        .description(
                                                "Local instance. This application is designed to run"
                                                        + " only on the user's own machine.")))
                .info(
                        new Info()
                                .title("Mailchimp Service API")
                                .version("1.0.0")
                                .contact(new Contact().name("CEAD"))
                                .license(new License().name("Internal use"))
                                .description(
                                        """
                                        Local, backend-only API for Mailchimp campaign/automation \
                                        reporting and contacts-file import. It runs on the user's \
                                        own machine, stores nothing in a database, and writes every \
                                        result to an .xlsx file.

                                        **All operations here are free** — Mailchimp does not \
                                        charge per API call. This service never contacts Lusha or \
                                        any other provider.

                                        ## How to choose an operation

                                        | The user wants… | Call |
                                        |---|---|
                                        | Statistics for all their campaigns | `POST /api/v1/mailchimp/exports/campaigns` |
                                        | Statistics for one named campaign | `POST /api/v1/mailchimp/exports/campaigns/{campaignId}` |
                                        | The same, without duplicate emails or companies | the same endpoints with `deduplicateBy` |
                                        | Automation/customer-journey emails | `GET /api/v1/mailchimp/automations`, then `.../{workflowId}/emails` |
                                        | A prospect file turned into an audience + draft campaign | `POST /api/v1/mailchimp/imports/from-file` |
                                        | To know whether credentials are set up | `GET /api/v1/system/configuration` |

                                        ## Finding new prospects first

                                        This service never searches for prospects — that is a \
                                        separate Lusha service's job. The combined flow is now two \
                                        calls instead of one: run a search on the Lusha service \
                                        (`POST /api/v1/lusha/prospects/export`), then hand this \
                                        service's `POST /api/v1/mailchimp/imports/from-file` the \
                                        `file.filePath` it returned. Both calls, taken together, \
                                        reproduce what used to be a single `lusha-to-mailchimp` \
                                        endpoint.

                                        ## Reading a result

                                        Successful responses carry file metadata and counters, not \
                                        the dataset: exports routinely run to tens of thousands of \
                                        rows. Use `file.filePath` to read the data if it is needed.

                                        `status` distinguishes `SUCCESS` from `PARTIAL_SUCCESS` — \
                                        the latter means a file was produced but some records \
                                        failed, and the counters say how many.

                                        ## Reading an error

                                        Every failure returns the same shape. Branch on `code`, \
                                        never on `message`:

                                        | `code` | Meaning | What to do |
                                        |---|---|---|
                                        | `VALIDATION_ERROR` | The request was rejected locally. Nothing was called, nothing was charged. | Fix the request per `fieldErrors` and retry. |
                                        | `SECRET_NOT_FOUND` | A credential is not in the macOS Keychain. | Show the user the `security add-generic-password` command in the message. Do not retry. |
                                        | `AUTHENTICATION_ERROR` | Mailchimp rejected the stored credential. | Tell the user to check the key. Do not retry. |
                                        | `RATE_LIMIT_ERROR` | Mailchimp throttled us. | Wait, then retry unchanged. |
                                        | `CAMPAIGN_NOT_FOUND` / `AUDIENCE_NOT_FOUND` / `AUTOMATION_NOT_FOUND` | No such resource in the account. | Do not retry the same id. |
                                        | `EXTERNAL_API_ERROR` | Mailchimp failed. | Safe to retry once. |
                                        | `CONFIGURATION_ERROR` | This service's own config can't support the request yet (e.g. audience-defaults unset while creating a new audience). | Fix `application.yml`, then retry. |
                                        | `FILE_EXPORT_ERROR` | The file could not be written. | Check the export directory is writable. |
                                        | `INTERNAL_ERROR` | Unexpected local failure. | Report the `executionId` to the user. |

                                        `retryGuidance` on every error states the same thing \
                                        directly: `DO_NOT_RETRY`, `FIX_REQUEST_AND_RETRY`, \
                                        `RETRY_AFTER_DELAY` or `RETRY_SAFE`.

                                        Every response and every error carries an `executionId` \
                                        that matches the entries in `execution.log`.
                                        """));
    }
}
