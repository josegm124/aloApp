import { useState } from "react";
import { ApiError } from "../api/ApiClient";
import type { Auth } from "../auth/useAuth";

function errorMessageFor(err: unknown): string {
  if (err instanceof ApiError) {
    if (err.status === 0) return "No se pudo conectar con el servidor.";
    if (err.code === "INVALID_CREDENTIALS") return "Email o contraseña incorrectos.";
    return err.message;
  }
  return "Ocurrió un error inesperado. Intentá de nuevo.";
}

export function LoginForm({ auth, onSwitchToRegister }: { auth: Auth; onSwitchToRegister: () => void }) {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      await auth.login(email, password);
    } catch (err) {
      setError(errorMessageFor(err));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <form className="auth-form" onSubmit={handleSubmit}>
      <h1 className="app-title">AloCode</h1>
      <h2>Iniciar sesión</h2>
      <label>
        Email
        <input type="email" required value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email" />
      </label>
      <label>
        Contraseña
        <input
          type="password"
          required
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          autoComplete="current-password"
        />
      </label>
      {error && <p className="form-error">{error}</p>}
      <button type="submit" disabled={submitting}>
        {submitting ? "Entrando..." : "Entrar"}
      </button>
      <p className="form-switch">
        ¿No tenés cuenta?{" "}
        <button type="button" className="link-button" onClick={onSwitchToRegister}>
          Crear una
        </button>
      </p>
    </form>
  );
}
