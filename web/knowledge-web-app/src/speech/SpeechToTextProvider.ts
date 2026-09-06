/**
 * The swap point for a future STT provider (EPCC_PLAN.md Etapa 2: Web Speech API now, a cheaper/
 * better cloud provider later - explicit user intent, not premature abstraction). MicButton and
 * useSpeechToText depend only on this interface, never on WebSpeechProvider directly.
 */
export interface SpeechToTextCallbacks {
  onInterimResult: (transcript: string) => void;
  onFinalResult: (transcript: string) => void;
  /** Raw provider error code (e.g. "not-allowed", "no-speech") - translated to user text elsewhere. */
  onError: (errorCode: string) => void;
}

export interface SpeechToTextProvider {
  readonly isSupported: boolean;
  start(callbacks: SpeechToTextCallbacks): void;
  stop(): void;
}
