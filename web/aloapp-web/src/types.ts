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

export interface SubscriptionStatusResponse {
  status: SubscriptionStatusCode;
  products: string[];
  currentPeriodEnd: string | null;
  entitlements: Record<string, EntitlementStatusCode>;
}
