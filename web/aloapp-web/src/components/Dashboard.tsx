import { useEffect, useState } from "react";
import * as api from "../api/ApiClient";
import { ApiError } from "../api/ApiClient";
import type { Auth } from "../auth/useAuth";
import { BILLING_PRODUCTS, PRODUCT_LABELS, PRODUCT_PRICES, type BillingProduct, type SubscriptionStatusResponse } from "../types";
import { MeetingDocuments } from "./MeetingDocuments";
import { ProductIcon } from "./ProductIcon";

const STATUS_LABELS: Record<string, string> = {
  NONE: "Sin suscripción",
  ACTIVE: "Activa",
  PAST_DUE: "Pago pendiente",
  CANCELED: "Cancelada",
  INACTIVE: "Inactiva",
};

function errorMessageFor(err: unknown): string {
  if (err instanceof ApiError) {
    if (err.status === 0) return "No se pudo conectar con el servidor.";
    return err.message;
  }
  return "Ocurrió un error inesperado.";
}

export function Dashboard({ auth }: { auth: Auth }) {
  const [status, setStatus] = useState<SubscriptionStatusResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionInFlight, setActionInFlight] = useState<string | null>(null);

  async function loadStatus() {
    setLoading(true);
    setError(null);
    try {
      const accessToken = await auth.getValidAccessToken();
      if (!accessToken) throw new ApiError(401, "SESSION_EXPIRED", "Tu sesión expiró, iniciá sesión de nuevo.");
      const result = await api.getSubscriptionStatus(accessToken);
      setStatus(result);
    } catch (err) {
      setError(errorMessageFor(err));
    } finally {
      setLoading(false);
    }
  }

  const [checkoutBanner] = useState(() => {
    const params = new URLSearchParams(window.location.search);
    const checkout = params.get("checkout");
    if (checkout) window.history.replaceState({}, "", window.location.pathname);
    return checkout;
  });

  useEffect(() => {
    loadStatus();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function withAccessToken<T>(action: (accessToken: string) => Promise<T>): Promise<T | null> {
    const accessToken = await auth.getValidAccessToken();
    if (!accessToken) {
      setError("Tu sesión expiró, iniciá sesión de nuevo.");
      return null;
    }
    return action(accessToken);
  }

  async function handleSubscribe(product: BillingProduct | "full_bundle") {
    setActionInFlight(product);
    setError(null);
    try {
      const origin = window.location.origin;
      const result = await withAccessToken((accessToken) =>
        api.createCheckoutSession(accessToken, product, `${origin}/?checkout=success`, `${origin}/?checkout=cancelled`)
      );
      if (result) window.location.href = result.checkoutUrl;
    } catch (err) {
      setError(errorMessageFor(err));
    } finally {
      setActionInFlight(null);
    }
  }

  async function handleChangeProduct(product: string, action: "add" | "remove") {
    setActionInFlight(product);
    setError(null);
    try {
      const accessToken = await auth.getValidAccessToken();
      if (!accessToken) {
        setError("Tu sesión expiró, iniciá sesión de nuevo.");
        return;
      }
      await api.changeSubscriptionProduct(accessToken, product, action);
      await loadStatus();
    } catch (err) {
      setError(errorMessageFor(err));
    } finally {
      setActionInFlight(null);
    }
  }

  async function handleManageBilling() {
    setActionInFlight("portal");
    setError(null);
    try {
      const origin = window.location.origin;
      const result = await withAccessToken((accessToken) => api.createPortalSession(accessToken, origin));
      if (result) window.location.href = result.portalUrl;
    } catch (err) {
      setError(errorMessageFor(err));
    } finally {
      setActionInFlight(null);
    }
  }

  if (loading) return <p>Cargando tu plan...</p>;

  const activeProducts = new Set(status?.products ?? []);
  const hasSubscription = status !== null && status.status !== "NONE";
  const onBundle = activeProducts.has("FULL_BUNDLE");

  return (
    <div className="dashboard">
      <header className="dashboard-header">
        <h1 className="app-title">AloCode</h1>
        <button type="button" className="link-button" onClick={() => auth.logout()}>
          Cerrar sesión
        </button>
      </header>

      {checkoutBanner === "success" && (
        <p className="form-success">
          Pago procesado. Puede tardar unos segundos en reflejarse acá abajo - recargá si no ves el cambio.
        </p>
      )}
      {checkoutBanner === "cancelled" && <p className="form-error">Suscripción cancelada, no se realizó ningún cargo.</p>}

      {error && <p className="form-error">{error}</p>}

      <section className="plan-card">
        <h2>Tu plan</h2>
        <p>
          Estado: <strong>{STATUS_LABELS[status?.status ?? "NONE"]}</strong>
        </p>
        {status?.currentPeriodEnd && <p>Renueva: {new Date(status.currentPeriodEnd).toLocaleDateString()}</p>}
        <ul className="entitlement-list">
          {BILLING_PRODUCTS.map((product) => (
            <li key={product}>
              <ProductIcon product={product} /> {PRODUCT_LABELS[product]}:{" "}
              <span className={status?.entitlements[product] === "ACTIVE" ? "status-active" : "status-inactive"}>
                {status?.entitlements[product] === "ACTIVE" ? "Activo" : "Inactivo"}
              </span>
            </li>
          ))}
        </ul>
        {hasSubscription && (
          <button type="button" onClick={handleManageBilling} disabled={actionInFlight !== null}>
            {actionInFlight === "portal" ? "Abriendo..." : "Gestionar facturación"}
          </button>
        )}
      </section>

      {onBundle ? (
        <section className="products-card">
          <h2>Bundle completo</h2>
          <p>Incluye los 4 productos. Para volver a elegirlos por separado, primero salí del bundle.</p>
          <button
            type="button"
            onClick={() => handleChangeProduct("FULL_BUNDLE", "remove")}
            disabled={actionInFlight !== null}
          >
            {actionInFlight === "FULL_BUNDLE" ? "..." : "Salir del bundle"}
          </button>
        </section>
      ) : (
        <section className="products-card">
          <h2>{hasSubscription ? "Productos" : "Suscribite"}</h2>
          <ul className="product-list">
            {BILLING_PRODUCTS.map((product) => {
              const active = activeProducts.has(product);
              return (
                <li key={product}>
                  <span className="product-name">
                    <ProductIcon product={product} /> {PRODUCT_LABELS[product]}
                    <span className="product-price">{PRODUCT_PRICES[product]}</span>
                  </span>
                  {active ? (
                    <button
                      type="button"
                      onClick={() => handleChangeProduct(product, "remove")}
                      disabled={actionInFlight !== null}
                    >
                      {actionInFlight === product ? "..." : "Quitar"}
                    </button>
                  ) : (
                    <button
                      type="button"
                      onClick={() => (hasSubscription ? handleChangeProduct(product, "add") : handleSubscribe(product))}
                      disabled={actionInFlight !== null}
                    >
                      {actionInFlight === product ? "..." : hasSubscription ? "Agregar" : "Suscribirse"}
                    </button>
                  )}
                </li>
              );
            })}
            <li>
              <span className="product-name">
                <ProductIcon product="FULL_BUNDLE" /> Bundle completo (los 4 productos)
                <span className="product-price">{PRODUCT_PRICES.FULL_BUNDLE}</span>
              </span>
              <button
                type="button"
                onClick={() => (hasSubscription ? handleChangeProduct("FULL_BUNDLE", "add") : handleSubscribe("full_bundle"))}
                disabled={actionInFlight !== null}
              >
                {actionInFlight === "full_bundle" || actionInFlight === "FULL_BUNDLE" ? "..." : "Suscribirse"}
              </button>
            </li>
          </ul>
        </section>
      )}

      {status?.entitlements["MEETING"] === "ACTIVE" && <MeetingDocuments auth={auth} />}
    </div>
  );
}
