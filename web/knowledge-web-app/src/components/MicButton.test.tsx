import { describe, expect, it, vi } from "vitest";
import { act, fireEvent, render, screen } from "@testing-library/react";
import { MicButton } from "./MicButton";
import type { SpeechToTextCallbacks, SpeechToTextProvider } from "../speech/SpeechToTextProvider";

class FakeProvider implements SpeechToTextProvider {
  isSupported = true;
  callbacks: SpeechToTextCallbacks | null = null;

  start(callbacks: SpeechToTextCallbacks): void {
    this.callbacks = callbacks;
  }

  stop(): void {
  }
}

describe("MicButton", () => {
  it("renders nothing when the provider reports unsupported", () => {
    const provider = new FakeProvider();
    provider.isSupported = false;

    const { container } = render(
      <MicButton disabled={false} onTranscriptReady={vi.fn()} onError={vi.fn()} provider={provider} />
    );

    expect(container.firstChild).toBeNull();
  });

  it("submits the final transcript once recognition ends", () => {
    const provider = new FakeProvider();
    const onTranscriptReady = vi.fn();
    render(<MicButton disabled={false} onTranscriptReady={onTranscriptReady} onError={vi.fn()} provider={provider} />);

    fireEvent.pointerDown(screen.getByRole("button"));
    act(() => provider.callbacks?.onFinalResult("¿cómo se factura una orden?"));

    expect(onTranscriptReady).toHaveBeenCalledWith("¿cómo se factura una orden?");
  });

  it("does not submit an empty transcript", () => {
    const provider = new FakeProvider();
    const onTranscriptReady = vi.fn();
    render(<MicButton disabled={false} onTranscriptReady={onTranscriptReady} onError={vi.fn()} provider={provider} />);

    fireEvent.pointerDown(screen.getByRole("button"));
    act(() => provider.callbacks?.onFinalResult(""));

    expect(onTranscriptReady).not.toHaveBeenCalled();
  });

  it.each(["no-speech", "aborted"])("does not surface the silent error code %s", (code) => {
    const provider = new FakeProvider();
    const onError = vi.fn();
    render(<MicButton disabled={false} onTranscriptReady={vi.fn()} onError={onError} provider={provider} />);

    fireEvent.pointerDown(screen.getByRole("button"));
    act(() => provider.callbacks?.onError(code));

    expect(onError).not.toHaveBeenCalled();
  });

  it("surfaces real failures with their error code", () => {
    const provider = new FakeProvider();
    const onError = vi.fn();
    render(<MicButton disabled={false} onTranscriptReady={vi.fn()} onError={onError} provider={provider} />);

    fireEvent.pointerDown(screen.getByRole("button"));
    act(() => provider.callbacks?.onError("not-allowed"));

    expect(onError).toHaveBeenCalledWith("not-allowed");
  });

  it("shows the listening label and live interim transcript while recording", () => {
    const provider = new FakeProvider();
    render(<MicButton disabled={false} onTranscriptReady={vi.fn()} onError={vi.fn()} provider={provider} />);

    fireEvent.pointerDown(screen.getByRole("button"));
    expect(screen.getByRole("button").textContent).toBe("Escuchando...");

    act(() => provider.callbacks?.onInterimResult("¿cómo se"));
    expect(screen.getByText("¿cómo se")).toBeTruthy();
  });
});
