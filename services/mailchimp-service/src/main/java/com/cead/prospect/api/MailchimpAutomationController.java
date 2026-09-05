package com.cead.prospect.api;

import com.cead.prospect.api.dto.mailchimp.AutomationEmailResponse;
import com.cead.prospect.api.dto.mailchimp.AutomationSearchResponse;
import com.cead.prospect.api.dto.mailchimp.AutomationWorkflowResponse;
import com.cead.prospect.api.mapper.MailchimpApiMapper;
import com.cead.prospect.application.port.MailchimpClient;
import com.cead.prospect.domain.model.mailchimp.AutomationWorkflowSummary;
import com.cead.prospect.exception.ValidationException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Locale;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Discovery endpoints for Mailchimp automation (customer journey / classic automation) workflows.
 *
 * <p>Automation emails are never returned by {@code GET /campaigns}, so they never appear from
 * {@link MailchimpExportController}'s all-campaigns export. These endpoints let a caller find a
 * workflow's id, an email's id within it, or both by name — then
 * {@code POST /api/v1/mailchimp/exports/automations/{workflowId}/emails/{emailId}} (on
 * {@link MailchimpExportController}) exports it with the exact same schema as a regular campaign.
 */
@RestController
@RequestMapping("/api/v1/mailchimp/automations")
@Tag(
        name = "Mailchimp automations",
        description =
                "List automation workflows and the emails inside them. Free: none of this bills"
                        + " Mailchimp per call, and it never touches Lusha.")
public class MailchimpAutomationController {

    private final MailchimpClient mailchimpClient;
    private final MailchimpApiMapper mapper;

    public MailchimpAutomationController(MailchimpClient mailchimpClient, MailchimpApiMapper mapper) {
        this.mailchimpClient = mailchimpClient;
        this.mapper = mapper;
    }

    @GetMapping
    @Operation(
            summary = "List automation workflows",
            description =
                    """
                    Lists every automation (customer journey / classic automation) workflow in the \
                    account, with its id and name.

                    WHEN TO USE: the user asked about a flow/automation by name and you do not yet \
                    know its workflow id — e.g. "download the TXOne flow emails". Prefer \
                    GET /api/v1/mailchimp/automations/search when you already have a name to match; \
                    use this endpoint when you need the full list instead (e.g. to show the user what \
                    exists).

                    COST: free.
                    """)
    public List<AutomationWorkflowResponse> listAutomations() {
        return mailchimpClient.listAutomations().stream().map(mapper::toWorkflowResponse).toList();
    }

    @GetMapping("/{workflowId}/emails")
    @Operation(
            summary = "List the emails inside one automation workflow",
            description =
                    """
                    Lists every email in one workflow — name, id, subject line, status and send time.

                    WHEN TO USE: you already know the workflowId (from GET /api/v1/mailchimp/automations \
                    or its `search` variant) and need the emailId to export. The returned `emailId` is \
                    what POST /api/v1/mailchimp/exports/automations/{workflowId}/emails/{emailId} takes.

                    COST: free.
                    """)
    public List<AutomationEmailResponse> listAutomationEmails(
            @Parameter(description = "Workflow id, from GET /api/v1/mailchimp/automations.")
                    @PathVariable
                    String workflowId) {
        return mailchimpClient.listAutomationEmails(workflowId).stream()
                .map(mapper::toEmailResponse)
                .toList();
    }

    @GetMapping("/search")
    @Operation(
            summary = "Find a workflow and/or email by name, without knowing ids first",
            description =
                    """
                    Resolves a workflow and, optionally, an email inside it, by a case-insensitive \
                    substring match against their names (and, for emails, their subject line too).

                    WHEN TO USE: the user names things the way they see them in Mailchimp — "the \
                    TXOne flow", "the email called 'TXONE 2'" — not by id. Call with just `workflow` \
                    to resolve the workflow id; add `email` once you also need one email inside it.

                    AMBIGUITY IS NEVER GUESSED: if more than one workflow matches `workflow`, \
                    `workflowMatches` lists all of them and `emailMatches` stays empty — read \
                    `message` and either narrow the search or ask the user which one they meant. The \
                    same applies if `workflow` matches none.

                    COST: free.
                    """)
    public AutomationSearchResponse search(
            @Parameter(description = "Case-insensitive substring to match against workflow names.")
                    @RequestParam(required = false)
                    String workflow,
            @Parameter(
                            description =
                                    "Case-insensitive substring to match against email names or"
                                            + " subject lines, within the single resolved workflow.")
                    @RequestParam(required = false)
                    String email) {

        if (isBlank(workflow) && isBlank(email)) {
            throw new ValidationException("At least one of `workflow` or `email` must be supplied.");
        }

        List<AutomationWorkflowSummary> allWorkflows = mailchimpClient.listAutomations();
        List<AutomationWorkflowSummary> workflowMatches =
                isBlank(workflow)
                        ? allWorkflows
                        : allWorkflows.stream().filter(w -> contains(w.title(), workflow)).toList();

        if (isBlank(email)) {
            String message =
                    workflowMatches.size() == 1
                            ? ("One workflow matched: '%s'. Call GET /api/v1/mailchimp/automations/%s/emails"
                                            + " to see its emails, or repeat this search with `email` set.")
                                    .formatted(workflowMatches.get(0).title(), workflowMatches.get(0).id())
                            : "%d workflow(s) matched '%s'.".formatted(workflowMatches.size(), workflow);
            return new AutomationSearchResponse(
                    workflowMatches.stream().map(mapper::toWorkflowResponse).toList(), List.of(), message);
        }

        if (workflowMatches.size() != 1) {
            String message =
                    workflowMatches.isEmpty()
                            ? "No workflow matched '%s'; cannot search its emails.".formatted(workflow)
                            : ("%d workflows matched '%s'; narrow it down (or pass the exact name)"
                                            + " before searching its emails.")
                                    .formatted(workflowMatches.size(), workflow);
            return new AutomationSearchResponse(
                    workflowMatches.stream().map(mapper::toWorkflowResponse).toList(), List.of(), message);
        }

        AutomationWorkflowSummary resolvedWorkflow = workflowMatches.get(0);
        List<AutomationEmailResponse> emailMatches =
                mailchimpClient.listAutomationEmails(resolvedWorkflow.id()).stream()
                        .filter(e -> contains(e.title(), email) || contains(e.subjectLine(), email))
                        .map(mapper::toEmailResponse)
                        .toList();

        return new AutomationSearchResponse(
                List.of(mapper.toWorkflowResponse(resolvedWorkflow)),
                emailMatches,
                "%d email(s) matched '%s' in workflow '%s'."
                        .formatted(emailMatches.size(), email, resolvedWorkflow.title()));
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private boolean contains(String haystack, String needle) {
        return haystack != null
                && haystack.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }
}
