import { describe, expect, it, vi } from "vitest";
import { act, renderHook } from "@testing-library/react";
import { useSpeechToText } from "./useSpeechToText";
import type { SpeechToTextCallbacks, SpeechToTextProvider } from "./SpeechToTextProvider";

/** No real SpeechRecognition needed - the hook only depends on the SpeechToTextProvider contract. */
class FakeProvider implements SpeechToTextProvider {
  isSupported = true;
  callbacks: SpeechToTextCallbacks | null = null;

  start(callbacks: SpeechToTextCallbacks): void {
    this.callbacks = callbacks;
  }

  stop(): void {
  }
}

describe("useSpeechToText", () => {
  it("starts idle", () => {
    const { result } = renderHook(() => useSpeechToText(new FakeProvider()));

    expect(result.current.status).toBe("idle");
  });

  it("transitions to listening on start and surfaces interim results", () => {
    const provider = new FakeProvider();
    const { result } = renderHook(() => useSpeechToText(provider));

    act(() => result.current.start(vi.fn()));
    expect(result.current.status).toBe("listening");

    act(() => provider.callbacks?.onInterimResult("hola"));
    expect(result.current.interimTranscript).toBe("hola");
  });

  it("returns to idle and calls onFinal with the final transcript", () => {
    const provider = new FakeProvider();
    const onFinal = vi.fn();
    const { result } = renderHook(() => useSpeechToText(provider));

    act(() => result.current.start(onFinal));
    act(() => provider.callbacks?.onFinalResult("¿cómo se factura una orden?"));

    expect(result.current.status).toBe("idle");
    expect(result.current.interimTranscript).toBe("");
    expect(onFinal).toHaveBeenCalledWith("¿cómo se factura una orden?");
  });

  it("transitions to error on a provider error", () => {
    const provider = new FakeProvider();
    const { result } = renderHook(() => useSpeechToText(provider));

    act(() => result.current.start(vi.fn()));
    act(() => provider.callbacks?.onError("not-allowed"));

    expect(result.current.status).toBe("error");
    expect(result.current.errorCode).toBe("not-allowed");
  });

  it("ignores a second start() call while already listening (guards against a duplicate press event)", () => {
    const provider = new FakeProvider();
    const startSpy = vi.spyOn(provider, "start");
    const { result } = renderHook(() => useSpeechToText(provider));

    act(() => {
      result.current.start(vi.fn());
      result.current.start(vi.fn());
    });

    expect(startSpy).toHaveBeenCalledTimes(1);
  });

  it("reports unsupported providers immediately without calling provider.start", () => {
    const provider = new FakeProvider();
    provider.isSupported = false;
    const startSpy = vi.spyOn(provider, "start");
    const { result } = renderHook(() => useSpeechToText(provider));

    act(() => result.current.start(vi.fn()));

    expect(result.current.status).toBe("error");
    expect(result.current.errorCode).toBe("not-supported");
    expect(startSpy).not.toHaveBeenCalled();
  });
});
