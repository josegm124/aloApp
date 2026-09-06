import { useRef, useState } from "react";
import { SpeechToTextProvider } from "./SpeechToTextProvider";

export type SpeechToTextStatus = "idle" | "listening" | "error";

/** State machine around a SpeechToTextProvider - MicButton drives this, never the provider directly. */
export function useSpeechToText(provider: SpeechToTextProvider) {
  const [status, setStatus] = useState<SpeechToTextStatus>("idle");
  const [interimTranscript, setInterimTranscript] = useState("");
  const [errorCode, setErrorCode] = useState<string | null>(null);
  const onFinalRef = useRef<((transcript: string) => void) | null>(null);
  // React's `status` state updates asynchronously, so a caller-side `status === "listening"`
  // guard can still see the stale "idle" value if two press events land in the same tick (e.g. a
  // touch's synthetic mouse event). This ref updates synchronously and is the real guard against
  // double-starting a session.
  const isActiveRef = useRef(false);

  function start(onFinal: (transcript: string) => void) {
    if (isActiveRef.current) return;

    if (!provider.isSupported) {
      setStatus("error");
      setErrorCode("not-supported");
      return;
    }

    isActiveRef.current = true;
    onFinalRef.current = onFinal;
    setStatus("listening");
    setErrorCode(null);
    setInterimTranscript("");

    provider.start({
      onInterimResult: (transcript) => setInterimTranscript(transcript),
      onFinalResult: (transcript) => {
        isActiveRef.current = false;
        setStatus("idle");
        setInterimTranscript("");
        onFinalRef.current?.(transcript);
      },
      onError: (code) => {
        isActiveRef.current = false;
        setStatus("error");
        setErrorCode(code);
      },
    });
  }

  function stop() {
    // Clear synchronously (don't wait for the provider's async onend/onerror) so an immediate
    // re-press isn't blocked by this ref while the just-stopped session is still winding down.
    // WebSpeechProvider.start() defensively discards a still-live previous instance, so the old
    // session's callbacks can never fire after a new one begins - safe to unblock right away.
    isActiveRef.current = false;
    provider.stop();
  }

  return {
    status,
    interimTranscript,
    errorCode,
    isSupported: provider.isSupported,
    start,
    stop,
  };
}
