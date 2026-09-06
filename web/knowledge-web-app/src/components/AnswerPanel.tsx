import { QuestionStatus } from "../types";

interface AnswerPanelProps {
  status: QuestionStatus;
  answer: string | null;
  streamingText: string;
  error: string | null;
}

export function AnswerPanel({ status, answer, streamingText, error }: AnswerPanelProps) {
  return (
    <div className="answer-panel">
      <h2 className="answer-title">Answer</h2>
      {status === "loading" && <p className="answer-loading">Pensando...</p>}
      {status === "error" && (
        <p className="answer-error" role="alert">
          {error}
        </p>
      )}
      {status === "idle" && !answer && <p className="answer-placeholder">Escribí una pregunta para empezar.</p>}
      {/* Partial text as it streams in - Gate 9: visible before generation fully completes. */}
      {status === "streaming" && <p className="answer-text">{streamingText}</p>}
      {/* The last completed answer stays visible through a later question's loading/error state. */}
      {status !== "streaming" && answer && <p className="answer-text">{answer}</p>}
    </div>
  );
}
