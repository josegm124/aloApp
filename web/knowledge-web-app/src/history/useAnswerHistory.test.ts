import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { act, renderHook } from "@testing-library/react";
import { useAnswerHistory } from "./useAnswerHistory";

const STORAGE_KEY = "meeting-knowledge-assistant:history";

describe("useAnswerHistory", () => {
  beforeEach(() => {
    window.localStorage.clear();
  });

  afterEach(() => {
    window.localStorage.clear();
  });

  it("starts empty when nothing is stored", () => {
    const { result } = renderHook(() => useAnswerHistory());
    expect(result.current.history).toEqual([]);
  });

  it("adds a new entry to the front (newest first) and persists it to localStorage", () => {
    const { result } = renderHook(() => useAnswerHistory());

    act(() => result.current.addEntry("¿Cómo se factura una orden?", "Se factura con..."));
    act(() => result.current.addEntry("¿Qué cabeceras requiere el login?", "Requiere..."));

    expect(result.current.history).toHaveLength(2);
    expect(result.current.history[0].question).toBe("¿Qué cabeceras requiere el login?");
    expect(result.current.history[1].question).toBe("¿Cómo se factura una orden?");

    const stored = JSON.parse(window.localStorage.getItem(STORAGE_KEY)!);
    expect(stored).toHaveLength(2);
    expect(stored[0].question).toBe("¿Qué cabeceras requiere el login?");
  });

  it("loads previously persisted history on mount", () => {
    window.localStorage.setItem(
      STORAGE_KEY,
      JSON.stringify([{ id: "1", question: "q", answer: "a", askedAt: new Date().toISOString() }])
    );

    const { result } = renderHook(() => useAnswerHistory());

    expect(result.current.history).toHaveLength(1);
    expect(result.current.history[0].question).toBe("q");
  });

  it("clears history from both state and localStorage", () => {
    const { result } = renderHook(() => useAnswerHistory());

    act(() => result.current.addEntry("q", "a"));
    expect(result.current.history).toHaveLength(1);

    act(() => result.current.clearHistory());

    expect(result.current.history).toEqual([]);
    expect(window.localStorage.getItem(STORAGE_KEY)).toBe("[]");
  });

  it("ignores corrupt localStorage content instead of throwing", () => {
    window.localStorage.setItem(STORAGE_KEY, "{not valid json");

    const { result } = renderHook(() => useAnswerHistory());

    expect(result.current.history).toEqual([]);
  });
});
