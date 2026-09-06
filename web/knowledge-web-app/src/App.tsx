import { useState } from "react";
import { QuestionForm } from "./components/QuestionForm";
import { AnswerPanel } from "./components/AnswerPanel";
import { AnswerHistory } from "./components/AnswerHistory";
import { askQuestionStream, ApiError } from "./api/ApiClient";
import { speechErrorMessageFor } from "./speech/errorMessages";
import { useAnswerHistory } from "./history/useAnswerHistory";
import { QuestionStatus } from "./types";
import "./App.css";

function errorMessageFor(err: unknown): string {
  if (err instanceof ApiError) {
    // -1: mid-stream failure - the backend already sent friendly Spanish text (ErrorMessages.forError),
    // there's no HTTP status to re-derive a message from (the response already started with 200).
    if (err.status === -1) return err.message;
    if (err.status === 0) return "No se pudo conectar con el servidor.";
    if (err.status === 400) return "La pregunta no es válida.";
    if (err.status === 503) return "No fue posible consultar la base de conocimiento.";
    if (err.status === 502) return "El proveedor de respuestas falló.";
  }
  return "Ocurrió un error inesperado. Intentá de nuevo.";
}

export function App() {
  const [status, setStatus] = useState<QuestionStatus>("idle");
  const [answer, setAnswer] = useState<string | null>(null);
  const [streamingText, setStreamingText] = useState("");
  const [error, setError] = useState<string | null>(null);
  const { history, addEntry, clearHistory } = useAnswerHistory();

  async function handleSubmit(question: string) {
    // A second line of defense beyond QuestionForm's own disabled state against concurrent submits.
    if (status === "loading" || status === "streaming") return;

    setStatus("loading");
    setError(null);
    setStreamingText("");

    let fullText = "";
    await askQuestionStream(question, {
      onDelta: (textDelta) => {
        fullText += textDelta;
        setStatus("streaming");
        setStreamingText(fullText);
      },
      onDone: () => {
        setAnswer(fullText);
        setStatus("success");
        addEntry(question, fullText);
      },
      onError: (err) => {
        setError(errorMessageFor(err));
        setStatus("error");
      },
    });
  }

  function handleMicError(errorCode: string) {
    setError(speechErrorMessageFor(errorCode));
    setStatus("error");
  }

  return (
    <main className="app">
      <h1 className="app-title">Meeting Knowledge Assistant</h1>
      <QuestionForm
        disabled={status === "loading" || status === "streaming"}
        onSubmit={handleSubmit}
        onMicError={handleMicError}
      />
      <AnswerPanel status={status} answer={answer} streamingText={streamingText} error={error} />
      <AnswerHistory entries={history} onClear={clearHistory} />
    </main>
  );
}
