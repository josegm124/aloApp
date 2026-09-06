import { useState } from "react";

export interface AnswerHistoryEntry {
  id: string;
  question: string;
  answer: string;
  askedAt: string;
}

const STORAGE_KEY = "meeting-knowledge-assistant:history";
// Client-side only cap - nothing here is sent to the backend, this just keeps localStorage from
// growing unbounded over a long-lived browser tab.
const MAX_ENTRIES = 50;

function readStoredHistory(): AnswerHistoryEntry[] {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    // Corrupt JSON, storage disabled, or a private-browsing quirk - start clean rather than crash.
    return [];
  }
}

function writeStoredHistory(entries: AnswerHistoryEntry[]): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(entries));
  } catch {
    // Storage full/unavailable - history just won't persist across reloads this session.
  }
}

/** Q&A history kept only in localStorage, never sent anywhere - newest entry first. */
export function useAnswerHistory() {
  const [history, setHistory] = useState<AnswerHistoryEntry[]>(() => readStoredHistory());

  function addEntry(question: string, answer: string) {
    const entry: AnswerHistoryEntry = {
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      question,
      answer,
      askedAt: new Date().toISOString(),
    };
    setHistory((prev) => {
      const next = [entry, ...prev].slice(0, MAX_ENTRIES);
      writeStoredHistory(next);
      return next;
    });
  }

  function clearHistory() {
    setHistory([]);
    writeStoredHistory([]);
  }

  return { history, addEntry, clearHistory };
}
