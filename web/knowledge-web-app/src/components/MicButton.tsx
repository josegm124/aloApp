import { useEffect, useMemo } from "react";
import { useSpeechToText } from "../speech/useSpeechToText";
import { WebSpeechProvider } from "../speech/WebSpeechProvider";
import type { SpeechToTextProvider } from "../speech/SpeechToTextProvider";

interface MicButtonProps {
  disabled: boolean;
  onTranscriptReady: (transcript: string) => void;
  onError: (errorCode: string) => void;
  /** Injectable for tests (a fake provider, no real SpeechRecognition needed) - defaults to WebSpeechProvider. */
  provider?: SpeechToTextProvider;
}

/**
 * Errors that don't warrant interrupting the user: "no-speech" fires naturally if they release
 * without saying anything (or on some browsers' internal silence timeout while still holding the
 * button), "aborted" fires on the browser's own cleanup when a new session starts before the last
 * one settled. Neither is a real failure worth a red error banner.
 */
const SILENT_ERROR_CODES = new Set(["no-speech", "aborted"]);

/**
 * Push-to-talk: hold to start listening, release to stop and submit whatever was transcribed.
 * Renders nothing when the browser doesn't support SpeechRecognition - typed input in
 * QuestionForm keeps working regardless (F13's graceful degradation).
 *
 * Uses the Pointer Events API (not separate mouse/touch handlers) so a single physical press
 * can't fire twice - touch devices otherwise dispatch a synthetic mousedown after touchstart,
 * which raced React's async state update and could silently start two recognition sessions per
 * press. pointercancel (not pointerleave) ends the press, so a press interrupted by the
 * browser's own mic-permission prompt stealing focus is handled correctly instead of the old
 * mouseleave handler misfiring mid-press and aborting the session before it started.
 *
 * The Web Speech API has no event distinguishing "waiting for the mic permission prompt" from
 * "actively listening" - both render as the same "Escuchando..." state here, which is honest
 * about what the underlying API actually exposes rather than faking a fourth state.
 */
export function MicButton({ disabled, onTranscriptReady, onError, provider: injectedProvider }: MicButtonProps) {
  const defaultProvider = useMemo(() => new WebSpeechProvider(), []);
  const provider = injectedProvider ?? defaultProvider;
  const { status, interimTranscript, errorCode, isSupported, start, stop } = useSpeechToText(provider);

  useEffect(() => {
    if (status === "error" && errorCode && !SILENT_ERROR_CODES.has(errorCode)) {
      onError(errorCode);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [status, errorCode]);

  if (!isSupported) {
    return null;
  }

  function handleStart() {
    // Not gated on `status === "listening"`: status only flips back to "idle" once the
    // provider's async onend/onFinalResult fires, which can lag a fast release. Checking it here
    // used a stale "listening" value from the *previous* press and silently swallowed the new
    // one - this was the reported bug (press does nothing, needs a second press). The hook's own
    // synchronous ref-based guard (useSpeechToText) is what actually prevents a double-start.
    if (disabled) return;
    start((transcript) => {
      if (transcript !== "") {
        onTranscriptReady(transcript);
      }
    });
  }

  function handleStop() {
    // stop() is safe to call even if nothing is active (WebSpeechProvider.stop() no-ops without
    // a live recognition instance) - no need to gate on `status`, same staleness reasoning as above.
    stop();
  }

  return (
    <div className="mic-wrap">
      <button
        type="button"
        className="mic-button"
        disabled={disabled}
        aria-pressed={status === "listening"}
        onPointerDown={handleStart}
        onPointerUp={handleStop}
        onPointerCancel={handleStop}
      >
        {status === "listening" ? "Escuchando..." : "🎤 Mantené para hablar"}
      </button>
      {status === "listening" && interimTranscript && <p className="mic-interim">{interimTranscript}</p>}
    </div>
  );
}
