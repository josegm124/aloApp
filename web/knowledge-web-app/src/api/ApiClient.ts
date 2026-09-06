const API_BASE_URL: string = import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8080";

/** status 0 means the request never reached the server (network/connection failure). */
export class ApiError extends Error {
  constructor(public readonly status: number, message: string) {
    super(message);
    this.name = "ApiError";
  }
}

export async function askQuestion(question: string): Promise<string> {
  let response: Response;
  try {
    response = await fetch(`${API_BASE_URL}/api/questions`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ question }),
    });
  } catch {
    throw new ApiError(0, "No se pudo conectar con el servidor.");
  }

  if (!response.ok) {
    throw new ApiError(response.status, `Backend returned ${response.status}`);
  }

  const data: { answer: string } = await response.json();
  return data.answer;
}

export interface StreamCallbacks {
  onDelta: (textDelta: string) => void;
  onDone: () => void;
  onError: (error: ApiError) => void;
}

function parseSseEvent(raw: string): { event: string; data: string } {
  let event = "message";
  const dataLines: string[] = [];
  for (const line of raw.split("\n")) {
    if (line.startsWith("event:")) event = line.slice("event:".length).trim();
    else if (line.startsWith("data:")) dataLines.push(line.slice("data:".length).trimStart());
  }
  return { event, data: dataLines.join("\n") };
}

/**
 * EventSource can't send a POST body, so this parses the text/event-stream response of a plain
 * fetch manually. Backend always emits start -> delta* -> done (codex plan section 8), even when
 * the configured LLM provider doesn't support streaming (DefaultKnowledgeEngine's fallback sends
 * the whole answer as a single delta) - so this is safe to use unconditionally.
 */
export async function askQuestionStream(question: string, callbacks: StreamCallbacks): Promise<void> {
  let response: Response;
  try {
    response = await fetch(`${API_BASE_URL}/api/questions/stream`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ question }),
    });
  } catch {
    callbacks.onError(new ApiError(0, "No se pudo conectar con el servidor."));
    return;
  }

  if (!response.ok || !response.body) {
    callbacks.onError(new ApiError(response.status, `Backend returned ${response.status}`));
    return;
  }

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });

    let boundary: number;
    while ((boundary = buffer.indexOf("\n\n")) !== -1) {
      const rawEvent = buffer.slice(0, boundary);
      buffer = buffer.slice(boundary + 2);
      const { event, data } = parseSseEvent(rawEvent);
      if (event === "delta") callbacks.onDelta(data);
      else if (event === "done") {
        callbacks.onDone();
        return;
      } else if (event === "error") {
        // Mid-stream failure: the response already started with 200, so there's no HTTP status
        // to report - status -1 marks this as already-friendly text from ErrorMessages.forError,
        // not one App.tsx should re-derive a message for from a status code.
        callbacks.onError(new ApiError(-1, data));
        return;
      }
    }
  }
}
