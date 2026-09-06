import { describe, expect, it } from "vitest";
import { speechErrorMessageFor } from "./errorMessages";

describe("speechErrorMessageFor", () => {
  it("maps not-supported to a browser-switch suggestion", () => {
    expect(speechErrorMessageFor("not-supported")).toContain("navegador");
  });

  it("maps not-allowed and service-not-allowed to a permissions message", () => {
    expect(speechErrorMessageFor("not-allowed")).toContain("micrófono");
    expect(speechErrorMessageFor("service-not-allowed")).toContain("micrófono");
  });

  it("maps audio-capture to a no-microphone message", () => {
    expect(speechErrorMessageFor("audio-capture")).toContain("micrófono");
  });

  it("falls back to a generic message for unknown codes", () => {
    expect(speechErrorMessageFor("some-unexpected-code")).toBe(
      "Ocurrió un error con el micrófono. Intentá de nuevo."
    );
  });
});
