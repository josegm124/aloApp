import { SiGmail, SiMailchimp } from "react-icons/si";
import type { BillingProduct } from "../types";

/**
 * Official brand marks (Simple Icons - monochrome, the standard low-risk way to show "works with
 * X" without needing each company's own brand-guideline-restricted full-color logo, which Google
 * in particular limits to specific approved contexts like "Sign in with Google" buttons) for the
 * two products that have one. Lusha has no Simple Icons entry, and Meeting Knowledge Assistant
 * isn't a third-party brand at all (it's aloApp's own product) - both keep the generic emoji.
 */
export function ProductIcon({ product }: { product: BillingProduct | "FULL_BUNDLE" }) {
  switch (product) {
    case "MAILCHIMP":
      return <SiMailchimp className="product-icon" aria-hidden="true" />;
    case "GMAIL":
      return <SiGmail className="product-icon" aria-hidden="true" />;
    case "LUSHA":
      return (
        <span className="product-icon" aria-hidden="true">
          🔍
        </span>
      );
    case "MEETING":
      return (
        <span className="product-icon" aria-hidden="true">
          💬
        </span>
      );
    case "FULL_BUNDLE":
      return (
        <span className="product-icon" aria-hidden="true">
          📦
        </span>
      );
  }
}
