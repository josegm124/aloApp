package com.cead.prospect.exception;

/**
 * The operation was stopped to protect Lusha credits.
 *
 * <p>Raised either defensively (our own pre-flight guard refused a request that could burn credits
 * without producing usable output) or reactively (Lusha answered HTTP 402). Never retried
 * automatically, and never triggered by a scheduled job — Lusha is on-demand only.
 */
public class CreditRiskException extends ProspectAutomationException {

    public CreditRiskException(String message, String technicalDetail) {
        super(ErrorCode.LUSHA_CREDIT_RISK, message, technicalDetail);
    }
}
