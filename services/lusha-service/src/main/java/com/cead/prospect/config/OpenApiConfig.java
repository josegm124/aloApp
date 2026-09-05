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
 * kind of request, what it costs, and how to read an error. An LLM planning a call reads this
 * document and nothing else, so anything it needs to decide correctly has to be stated here.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI lushaServiceOpenApi(@Value("${server.port:8081}") int port) {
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
                                .title("Lusha Service API")
                                .version("1.0.0")
                                .contact(new Contact().name("CEAD"))
                                .license(new License().name("Internal use"))
                                .description(
                                        """
                                        Local, backend-only API for Lusha prospecting. It runs on \
                                        the user's own machine, stores nothing in a database, and \
                                        writes every result to an .xlsx file. This service never \
                                        contacts Mailchimp or any other provider.

                                        ## Cost — the most important thing in this API

                                        **Every operation here can spend the user's Lusha credits.** \
                                        The search is billed per result returned, and unlocking an \
                                        email or a phone number is billed again, per contact, per \
                                        field.

                                        Consequences for an automated caller:

                                        * Leave `reveal` empty unless the user actually needs \
                                          emails or phone numbers. An empty `reveal` still returns \
                                          names, job titles and companies.
                                        * Set `maxRevealCredits` on any call that reveals data. If \
                                          the estimate exceeds it, the operation stops before \
                                          spending anything.
                                        * Set `maxResults` while exploring.
                                        * Use `deduplicateBy` — it is applied before unlocking, so \
                                          it lowers the bill as well as tidying the output.
                                        * **Never retry a failed call automatically.** Report the \
                                          error to the user instead.
                                        * Nothing here runs on a timer. Every call is an explicit, \
                                          on-demand spend.

                                        ## Getting these prospects into Mailchimp

                                        This service never writes to Mailchimp — that is a separate \
                                        Mailchimp service's job. After a search here, hand the \
                                        response's `file.filePath` to that service's \
                                        `POST /api/v1/mailchimp/imports/from-file`. Together, the \
                                        two calls reproduce what used to be a single \
                                        `lusha-to-mailchimp` endpoint.

                                        ## Reading a result

                                        Successful responses carry file metadata and counters, not \
                                        the dataset: exports can run to thousands of rows. Use \
                                        `file.filePath` to read the data if it is needed.

                                        ## Reading an error

                                        Every failure returns the same shape. Branch on `code`, \
                                        never on `message`:

                                        | `code` | Meaning | What to do |
                                        |---|---|---|
                                        | `VALIDATION_ERROR` | The request was rejected locally. Nothing was called, nothing was charged. | Fix the request per `fieldErrors` and retry. |
                                        | `SECRET_NOT_FOUND` | The Lusha credential is not in the macOS Keychain. | Show the user the `security add-generic-password` command in the message. Do not retry. |
                                        | `AUTHENTICATION_ERROR` | Lusha rejected the stored credential. | Tell the user to check the key. Do not retry. |
                                        | `LUSHA_CREDIT_RISK` | Refused on cost grounds, or Lusha is out of credits. | Report to the user. **Never retry.** |
                                        | `RATE_LIMIT_ERROR` | Lusha throttled us. | Wait, then retry unchanged. |
                                        | `EXTERNAL_API_ERROR` | Lusha failed. | Ask the user before retrying. |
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
