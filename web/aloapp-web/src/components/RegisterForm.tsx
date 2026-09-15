import { useState } from "react";
import { ApiError } from "../api/ApiClient";
import type { Auth } from "../auth/useAuth";

function errorMessageFor(err: unknown): string {
  if (err instanceof ApiError) {
    if (err.status === 0) return "No se pudo conectar con el servidor.";
    if (err.code === "DUPLICATE_EMAIL") return "Ya existe una cuenta con ese email.";
    return err.message;
  }
  return "Ocurrió un error inesperado. Intentá de nuevo.";
}

export function RegisterForm({ auth, onSwitchToLogin }: { auth: Auth; onSwitchToLogin: () => void }) {
  const [displayName, setDisplayName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      await auth.register(email, password, displayName);
    } catch (err) {
      setError(errorMessageFor(err));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <form className="auth-form" onSubmit={handleSubmit}>
      <h1 className="app-title">AloCode</h1>
      <h2>Crear cuenta</h2>
      <label>
        Nombre
        <input required value={displayName} onChange={(e) => setDisplayName(e.target.value)} autoComplete="name" />
      </label>
      <label>
        Email
        <input type="email" required value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email" />
      </label>
      <label>
        Contraseña
        <input
          type="password"
          required
          minLength={8}
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          autoComplete="new-password"
        />
      </label>
      {error && <p className="form-error">{error}</p>}
      <button type="submit" disabled={submitting}>
        {submitting ? "Creando cuenta..." : "Crear cuenta"}
      </button>
      <p className="form-switch">
        ¿Ya tenés cuenta?{" "}
        <button type="button" className="link-button" onClick={onSwitchToLogin}>
          Iniciar sesión
        </button>
      </p>
    </form>
  );
}
