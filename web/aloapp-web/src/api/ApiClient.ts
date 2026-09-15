import type { BillingProduct, MeetingDocument, MeetingUploadResponse, SubscriptionStatusResponse, TokenPair } from "../types";

// No local Spring dev server implements the billing routes (they only exist as deployed Lambdas),
// so unlike knowledge-web-app's localhost default, this defaults straight to the live deployed
// AWS API - override with VITE_API_BASE_URL for a different environment.
const API_BASE_URL: string =
  import.meta.env.VITE_API_BASE_URL ?? "https://u8dpd7s2n1.execute-api.us-east-1.amazonaws.com/prod";

/** status 0 means the request never reached the server (network/connection failure). */
export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string
  ) {
    super(message);
    this.name = "ApiError";
  }
}

async function request<T>(path: string, options: RequestInit = {}, accessToken?: string): Promise<T> {
  let response: Response;
  try {
    response = await fetch(`${API_BASE_URL}${path}`, {
      ...options,
      headers: {
        "Content-Type": "application/json",
        ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}),
        ...options.headers,
      },
    });
  } catch {
    throw new ApiError(0, "NETWORK_ERROR", "No se pudo conectar con el servidor.");
  }

  if (response.status === 204) return undefined as T;

  let data: unknown = {};
  const text = await response.text();
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      // non-JSON body (e.g. API Gateway's own generic {"message":"..."} on an auth rejection) -
      // handled below via the response.ok check with whatever fields happen to be present.
    }
  }

  if (!response.ok) {
    const body = data as { code?: string; message?: string };
    throw new ApiError(response.status, body.code ?? "UNKNOWN_ERROR", body.message ?? `Backend returned ${response.status}`);
  }
  return data as T;
}

export function register(email: string, password: string, displayName: string): Promise<{ id: string; email: string }> {
  return request("/api/v1/auth/register", { method: "POST", body: JSON.stringify({ email, password, displayName }) });
}

export function login(email: string, password: string): Promise<TokenPair> {
  return request("/api/v1/auth/login", { method: "POST", body: JSON.stringify({ email, password }) });
}

export function refresh(refreshToken: string): Promise<TokenPair> {
  return request("/api/v1/auth/refresh", { method: "POST", body: JSON.stringify({ refreshToken }) });
}

export function logout(refreshToken: string): Promise<void> {
  return request("/api/v1/auth/logout", { method: "POST", body: JSON.stringify({ refreshToken }) });
}

export function getSubscriptionStatus(accessToken: string): Promise<SubscriptionStatusResponse> {
  return request("/billing/subscription", { method: "GET" }, accessToken);
}

export function createCheckoutSession(
  accessToken: string,
  product: BillingProduct | "full_bundle",
  successUrl: string,
  cancelUrl: string
): Promise<{ checkoutUrl: string }> {
  return request(
    "/billing/checkout",
    { method: "POST", body: JSON.stringify({ product: product.toLowerCase(), successUrl, cancelUrl }) },
    accessToken
  );
}

export function createPortalSession(accessToken: string, returnUrl: string): Promise<{ portalUrl: string }> {
  return request("/billing/portal", { method: "POST", body: JSON.stringify({ returnUrl }) }, accessToken);
}

export function changeSubscriptionProduct(accessToken: string, product: string, action: "add" | "remove"): Promise<void> {
  return request("/billing/products", { method: "POST", body: JSON.stringify({ product: product.toLowerCase(), action }) }, accessToken);
}

// Meeting Knowledge Assistant V1 (§13: upload/list/status/delete only - conversation stays MCP-only).
// These routes use the generic SaaS envelope ({success, data, ...}, F003 §8) that every product
// Lambda (unlike platform-service's own billing/auth DTOs) returns - unwrapped here so callers get
// the plain document shape.
interface SaasEnvelope<T> {
  success: boolean;
  data: T;
  executionId: string;
}

export async function requestMeetingDocumentUpload(accessToken: string, filename: string): Promise<MeetingUploadResponse> {
  const envelope = await request<SaasEnvelope<MeetingUploadResponse>>(
    "/meeting/documents",
    { method: "POST", body: JSON.stringify({ filename }) },
    accessToken
  );
  return envelope.data;
}

export async function listMeetingDocuments(accessToken: string): Promise<MeetingDocument[]> {
  const envelope = await request<SaasEnvelope<MeetingDocument[]>>("/meeting/documents", { method: "GET" }, accessToken);
  return envelope.data;
}

export async function deleteMeetingDocument(accessToken: string, documentId: string): Promise<void> {
  await request<SaasEnvelope<unknown>>(`/meeting/documents/${encodeURIComponent(documentId)}`, { method: "DELETE" }, accessToken);
}

/** The actual file bytes never pass through the aloApp API - this PUTs directly to the presigned S3 URL requestMeetingDocumentUpload returned. */
export async function uploadMeetingDocumentFile(uploadUrl: string, uploadMethod: string, file: File): Promise<void> {
  let response: Response;
  try {
    response = await fetch(uploadUrl, { method: uploadMethod, body: file });
  } catch {
    throw new ApiError(0, "NETWORK_ERROR", "No se pudo subir el archivo.");
  }
  if (!response.ok) {
    throw new ApiError(response.status, "UPLOAD_FAILED", "No se pudo subir el archivo.");
  }
}
