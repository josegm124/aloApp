#!/usr/bin/env node
// MCP adapter for gmail-service (F004). Production aloApp SaaS MCP ONLY - there is no local mode:
// unlike Mailchimp/Lusha, Gmail never had a working local Node/Java dev path before this feature,
// so this server always calls the remote HTTPS aloApp API via the shared aloApp auth/client
// module (../shared/aloapp-api-client.js - Stage 1), which transparently refreshes the 15-minute
// access token and rotates the refresh token, surviving both a long session and a process
// restart. It never talks to the Gmail API directly, never touches GNOME Keyring, and never
// spawns a local process.
//
// mcp/email-mcp (Python) remains a separate, unrelated, local/personal utility - this server does
// not depend on it, replace it, or share any code/config with it. Do not confuse the two:
//   legacy email-mcp (Python): local/personal utility, unchanged by this feature.
//   this gmail-mcp (Node):     aloApp SaaS product, the only supported production path.
//
// Server construction is factored into createServer() so tests can drive the real McpServer over
// an in-memory transport (see index.test.js) without spawning a process or touching stdio - the
// bottom of this file only calls it and connects stdio when run directly (`node index.js`), not
// when imported.

import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { z } from "zod";
import { pathToFileURL } from "node:url";
import { createAloAppApiClient } from "../shared/aloapp-api-client.js";

function toolText(value) {
  return { content: [{ type: "text", text: typeof value === "string" ? value : JSON.stringify(value, null, 2) }] };
}

function toolError(err) {
  const body = err && err.body ? err.body : { message: err?.message ?? String(err) };
  return { content: [{ type: "text", text: JSON.stringify(body, null, 2) }], isError: true };
}

function queryString(params) {
  const qs = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== "") {
      qs.set(key, String(value));
    }
  }
  const s = qs.toString();
  return s ? `?${s}` : "";
}

/**
 * @param {object} opts
 * @param {object} opts.client - an object with a `call(method, path, body, timeoutMs)` method -
 *   normally the shared aloApp API client, injectable here for tests.
 */
export function createServer({ client } = {}) {
  const server = new McpServer({ name: "gmail-mcp", version: "1.0.0" });

  server.tool(
    "list_connected_accounts",
    "Lists every Gmail account the signed-in aloApp user has connected, including one that needs " +
      "reconnecting (status DISABLED / GMAIL_REAUTHORIZATION_REQUIRED next time it's used). Call " +
      "this before list_emails/get_email/search_emails if you don't already know which connected " +
      "account (accountId, the connected email address) the user means.",
    {},
    async () => {
      try {
        return toolText(await client.call("GET", "/gmail/accounts"));
      } catch (err) {
        return toolError(err);
      }
    },
  );

  server.tool(
    "connect_gmail_account",
    "Starts connecting a new Gmail account to the signed-in aloApp user via Google OAuth. Returns " +
      "an authorizationUrl - present this to the user as a link to open in their own browser (you " +
      "cannot open it for them). After they approve access in Google's consent screen, Google " +
      "redirects them back to aloApp, which finishes the connection automatically - nothing else to " +
      "call here. Use list_connected_accounts afterward to confirm the new account appears.",
    {},
    async () => {
      try {
        return toolText(await client.call("POST", "/gmail/accounts/connect"));
      } catch (err) {
        return toolError(err);
      }
    },
  );

  server.tool(
    "disconnect_gmail_account",
    "Permanently disconnects one Gmail account from the signed-in aloApp user. Only that one " +
      "account is affected - any other connected Gmail account (or other provider) keeps working " +
      "unchanged. This cannot be undone from here; the user would need to reconnect via " +
      "connect_gmail_account.",
    {
      accountId: z.string().describe("The connected Gmail address to disconnect, from list_connected_accounts."),
    },
    async ({ accountId }) => {
      try {
        return toolText(await client.call("DELETE", `/gmail/accounts/${encodeURIComponent(accountId)}`));
      } catch (err) {
        return toolError(err);
      }
    },
  );

  server.tool(
    "list_emails",
    "Lists recent emails, newest first, across one or all of the user's connected Gmail accounts. " +
      "Read-only - never sends, replies, forwards, deletes, or changes labels. For structured " +
      "filtering (date range, sender, subject, keywords) use search_emails instead.",
    {
      account: z
        .string()
        .optional()
        .describe("Limit to one connected Gmail address (from list_connected_accounts). Omit to search every connected account."),
      unread: z.boolean().optional().describe("true = only unread, false = only read, omit = both."),
      limit: z.number().int().positive().optional().describe("Max emails to return (default 25, max 200)."),
    },
    async ({ account, unread, limit }) => {
      try {
        const qs = queryString({ account, unread, limit });
        return toolText(await client.call("GET", `/gmail/messages${qs}`));
      } catch (err) {
        return toolError(err);
      }
    },
  );

  server.tool(
    "get_email",
    "Fetches one email's full content - body, labels, and attachment metadata (not attachment " +
      "content) - by its messageId (from list_emails or search_emails). Read-only.",
    {
      messageId: z.string(),
      account: z
        .string()
        .optional()
        .describe("Which connected Gmail account this message belongs to. Required if the user has more than one connected account."),
    },
    async ({ messageId, account }) => {
      try {
        const qs = queryString({ account });
        return toolText(await client.call("GET", `/gmail/messages/${encodeURIComponent(messageId)}${qs}`));
      } catch (err) {
        return toolError(err);
      }
    },
  );

  server.tool(
    "search_emails",
    "Searches emails with structured filters - date range, read/unread, sender, recipient, " +
      "subject, free-text keywords - across one or all of the user's connected Gmail accounts. " +
      "Read-only. Prefer this over list_emails whenever the user gives any filter criteria.",
    {
      account: z.string().optional().describe("Limit to one connected Gmail address. Omit to search every connected account."),
      fromDate: z.string().optional().describe("ISO date YYYY-MM-DD, inclusive lower bound."),
      toDate: z.string().optional().describe("ISO date YYYY-MM-DD, inclusive upper bound."),
      unread: z.boolean().optional(),
      sender: z.string().optional().describe("Match the From address/name."),
      recipient: z.string().optional().describe("Match a To/Cc/Bcc address/name."),
      subject: z.string().optional(),
      keywords: z.string().optional().describe("Free-text search across the message."),
      limit: z.number().int().positive().optional().describe("Max emails to return (default 25, max 200)."),
    },
    async ({ account, fromDate, toDate, unread, sender, recipient, subject, keywords, limit }) => {
      try {
        const qs = queryString({ account, fromDate, toDate, unread, sender, recipient, subject, keywords, limit });
        return toolText(await client.call("GET", `/gmail/search${qs}`));
      } catch (err) {
        return toolError(err);
      }
    },
  );

  return server;
}

// ---------------------------------------------------------------------------
// Entry point - only runs when this file is executed directly (`node index.js`), never on import.
// ---------------------------------------------------------------------------

const isMain = process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;
if (isMain) {
  const apiBaseUrl = process.env.ALOAPP_API_BASE_URL;
  const refreshToken = process.env.ALOAPP_REFRESH_TOKEN;
  if (!apiBaseUrl) {
    console.error("ALOAPP_API_BASE_URL is required (the deployed aloApp API, e.g. https://xyz.execute-api.us-east-1.amazonaws.com/prod).");
    process.exit(1);
  }

  const client = createAloAppApiClient({
    serverName: "gmail",
    sessionId: process.env.ALOAPP_SESSION_ID ?? "gmail",
    apiBaseUrl,
    accessToken: process.env.ALOAPP_ACCESS_TOKEN,
    refreshToken,
  });
  const server = createServer({ client });

  const transport = new StdioServerTransport();
  await server.connect(transport);
}
