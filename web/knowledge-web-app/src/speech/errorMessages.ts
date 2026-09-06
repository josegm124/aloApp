/**
 * Maps SpeechRecognition error codes (per the Web Speech API spec, plus this project's own
 * "not-supported") to friendly Spanish text - same pattern as ApiClient.ts's ApiError handling
 * in App.tsx.
 */
export function speechErrorMessageFor(errorCode: string): string {
  switch (errorCode) {
    case "not-supported":
      return "Tu navegador no soporta reconocimiento de voz. Probá con Chrome o Edge, o escribí la pregunta.";
    case "not-allowed":
    case "service-not-allowed":
      return "No se pudo acceder al micrófono. Revisá los permisos del navegador.";
    case "audio-capture":
      return "No se encontró un micrófono disponible.";
    case "network":
      return "Problema de red al reconocer la voz. Probá de nuevo.";
    case "language-not-supported":
      return "El idioma configurado no está soportado por el reconocimiento de voz.";
    default:
      return "Ocurrió un error con el micrófono. Intentá de nuevo.";
  }
}
