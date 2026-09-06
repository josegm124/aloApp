import type { SpeechToTextCallbacks, SpeechToTextProvider } from "./SpeechToTextProvider";
import type { SpeechRecognition, SpeechRecognitionConstructor } from "./webSpeechTypes";

function getSpeechRecognitionConstructor(): SpeechRecognitionConstructor | undefined {
  return window.SpeechRecognition ?? window.webkitSpeechRecognition;
}

/**
 * Wraps the browser's native SpeechRecognition. continuous+interimResults so a push-to-talk hold
 * doesn't cut off on a mid-sentence pause; the final transcript is whatever accumulated by the
 * time stop() ends recognition (fired via the "end" event, not "result" - a result can be final
 * without being the last one when continuous=true).
 */
export class WebSpeechProvider implements SpeechToTextProvider {
  private recognition: SpeechRecognition | null = null;

  get isSupported(): boolean {
    return getSpeechRecognitionConstructor() !== undefined;
  }

  start(callbacks: SpeechToTextCallbacks): void {
    const Recognition = getSpeechRecognitionConstructor();
    if (!Recognition) {
      callbacks.onError("not-supported");
      return;
    }

    // A stale instance can still be alive here if a prior press's "end" event hasn't fired yet
    // (e.g. a fast release-then-repress) - abort() it so it can't hold the mic or fire callbacks
    // into a session that's no longer the active one.
    if (this.recognition) {
      const stale = this.recognition;
      stale.onend = null;
      stale.onerror = null;
      stale.onresult = null;
      stale.abort();
    }

    const recognition = new Recognition();
    recognition.continuous = true;
    recognition.interimResults = true;
    recognition.lang = "es-MX";

    let finalTranscript = "";

    recognition.onresult = (event) => {
      let interim = "";
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const result = event.results[i];
        const transcript = result[0].transcript;
        if (result.isFinal) {
          finalTranscript += transcript;
        } else {
          interim += transcript;
        }
      }
      if (interim) callbacks.onInterimResult(interim);
    };

    recognition.onerror = (event) => {
      callbacks.onError(event.error);
    };

    recognition.onend = () => {
      callbacks.onFinalResult(finalTranscript.trim());
      this.recognition = null;
    };

    this.recognition = recognition;
    recognition.start();
  }

  stop(): void {
    this.recognition?.stop();
  }
}
