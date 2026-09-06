import { AnswerHistoryEntry } from "../history/useAnswerHistory";

interface AnswerHistoryProps {
  entries: AnswerHistoryEntry[];
  onClear: () => void;
}

function formatTime(iso: string): string {
  return new Date(iso).toLocaleString("es-MX", { dateStyle: "short", timeStyle: "short" });
}

/** Stack of past Q&A pairs, newest on top - purely local (see useAnswerHistory), nothing sent to the backend. */
export function AnswerHistory({ entries, onClear }: AnswerHistoryProps) {
  if (entries.length === 0) {
    return null;
  }

  return (
    <section className="history">
      <div className="history-header">
        <h2 className="history-title">Historial</h2>
        <button type="button" className="history-clear" onClick={onClear}>
          Borrar
        </button>
      </div>
      <ul className="history-list">
        {entries.map((entry) => (
          <li key={entry.id} className="history-item">
            <p className="history-question">{entry.question}</p>
            <p className="history-answer">{entry.answer}</p>
            <time className="history-time" dateTime={entry.askedAt}>
              {formatTime(entry.askedAt)}
            </time>
          </li>
        ))}
      </ul>
    </section>
  );
}
