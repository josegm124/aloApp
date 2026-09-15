export interface TokenPair {
  accessToken: string;
  accessTokenExpiresAt: string;
  refreshToken: string;
  refreshTokenExpiresAt: string;
}

/** Mirrors com.cead.platform.domain.billing.SubscriptionStatus, plus "NONE" for no subscription yet. */
export type SubscriptionStatusCode = "NONE" | "ACTIVE" | "PAST_DUE" | "CANCELED" | "INACTIVE";

export type EntitlementStatusCode = "ACTIVE" | "INACTIVE";

export const BILLING_PRODUCTS = ["MAILCHIMP", "LUSHA", "GMAIL", "MEETING"] as const;
export type BillingProduct = (typeof BILLING_PRODUCTS)[number];

export const PRODUCT_LABELS: Record<BillingProduct, string> = {
  MAILCHIMP: "Mailchimp",
  LUSHA: "Lusha",
  GMAIL: "Gmail",
  MEETING: "Meeting Knowledge Assistant",
};

/**
 * Display-only, mirrors the real Stripe Test Mode catalog (StripeProductCatalog is the backend's
 * sole source of truth for the actual charge - this never drives what gets sent to the API).
 */
export const PRODUCT_PRICES: Record<BillingProduct | "FULL_BUNDLE", string> = {
  MAILCHIMP: "$9.99/mes",
  LUSHA: "$9.99/mes",
  GMAIL: "$9.99/mes",
  MEETING: "$14.99/mes",
  FULL_BUNDLE: "$19.99/mes",
};

export interface SubscriptionStatusResponse {
  status: SubscriptionStatusCode;
  products: string[];
  currentPeriodEnd: string | null;
  entitlements: Record<string, EntitlementStatusCode>;
}

/** Mirrors com.cead.meeting.domain.document.DocumentStatus. */
export type MeetingDocumentStatus = "PENDING" | "PROCESSING" | "READY" | "FAILED";

export interface MeetingDocument {
  documentId: string;
  filename: string;
  status: MeetingDocumentStatus;
  chunkCount: number;
  failureReason: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface MeetingUploadResponse {
  documentId: string;
  uploadUrl: string;
  uploadMethod: string;
}
