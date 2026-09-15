import { useEffect, useRef, useState } from "react";
import * as api from "../api/ApiClient";
import { ApiError } from "../api/ApiClient";
import type { Auth } from "../auth/useAuth";
import type { MeetingDocument } from "../types";

const STATUS_LABELS: Record<string, string> = {
  PENDING: "Pendiente",
  PROCESSING: "Procesando",
  READY: "Listo",
  FAILED: "Falló",
};

function errorMessageFor(err: unknown): string {
  if (err instanceof ApiError) {
    if (err.status === 0) return "No se pudo conectar con el servidor.";
    return err.message;
  }
  return "Ocurrió un error inesperado.";
}

/**
 * §13: upload/list/status/delete only - the Q&A conversation itself stays MCP-only (no chat UI
 * here, per explicit instruction not to build one unless needed for V1).
 */
export function MeetingDocuments({ auth }: { auth: Auth }) {
  const [documents, setDocuments] = useState<MeetingDocument[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [uploading, setUploading] = useState(false);
  const fileInputRef = useRef<HTMLInputElement>(null);

  async function loadDocuments() {
    try {
      const accessToken = await auth.getValidAccessToken();
      if (!accessToken) throw new ApiError(401, "SESSION_EXPIRED", "Tu sesión expiró, iniciá sesión de nuevo.");
      setDocuments(await api.listMeetingDocuments(accessToken));
      setError(null);
    } catch (err) {
      setError(errorMessageFor(err));
    }
  }

  useEffect(() => {
    loadDocuments();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Light auto-refresh while ingestion is still running, so the status badge updates on its own
  // without the user having to click "Actualizar" repeatedly - stops once nothing is in flight.
  useEffect(() => {
    const stillProcessing = documents?.some((d) => d.status === "PENDING" || d.status === "PROCESSING") ?? false;
    if (!stillProcessing) return;
    const timer = setInterval(loadDocuments, 5_000);
    return () => clearInterval(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [documents]);

  async function handleUpload() {
    const file = fileInputRef.current?.files?.[0];
    if (!file) return;
    setUploading(true);
    setError(null);
    try {
      const accessToken = await auth.getValidAccessToken();
      if (!accessToken) throw new ApiError(401, "SESSION_EXPIRED", "Tu sesión expiró, iniciá sesión de nuevo.");
      const { uploadUrl, uploadMethod } = await api.requestMeetingDocumentUpload(accessToken, file.name);
      await api.uploadMeetingDocumentFile(uploadUrl, uploadMethod, file);
      if (fileInputRef.current) fileInputRef.current.value = "";
      await loadDocuments();
    } catch (err) {
      setError(errorMessageFor(err));
    } finally {
      setUploading(false);
    }
  }

  async function handleDelete(documentId: string) {
    setError(null);
    try {
      const accessToken = await auth.getValidAccessToken();
      if (!accessToken) throw new ApiError(401, "SESSION_EXPIRED", "Tu sesión expiró, iniciá sesión de nuevo.");
      await api.deleteMeetingDocument(accessToken, documentId);
      await loadDocuments();
    } catch (err) {
      setError(errorMessageFor(err));
    }
  }

  return (
    <section className="meeting-documents-card">
      <h2>Meeting Knowledge Assistant</h2>
      <p>Subí tus notas o transcripciones (.txt, .md, .docx, .pdf) para poder preguntarle sobre ellas desde tu asistente MCP.</p>

      <div className="meeting-upload-row">
        <input ref={fileInputRef} type="file" accept=".txt,.md,.docx,.pdf" disabled={uploading} />
        <button type="button" onClick={handleUpload} disabled={uploading}>
          {uploading ? "Subiendo..." : "Subir documento"}
        </button>
      </div>

      {error && <p className="form-error">{error}</p>}

      {documents === null ? (
        <p>Cargando documentos...</p>
      ) : documents.length === 0 ? (
        <p>Todavía no subiste ningún documento.</p>
      ) : (
        <ul className="meeting-document-list">
          {documents.map((doc) => (
            <li key={doc.documentId}>
              <span className="meeting-document-name">{doc.filename}</span>
              <span className={`meeting-document-status meeting-document-status-${doc.status.toLowerCase()}`}>
                {STATUS_LABELS[doc.status] ?? doc.status}
              </span>
              {doc.status === "FAILED" && doc.failureReason && <span className="meeting-document-failure">{doc.failureReason}</span>}
              <button type="button" className="link-button" onClick={() => handleDelete(doc.documentId)}>
                Eliminar
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
