/// <reference types="vitest/config" />
import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5174,
  },
  test: {
    environment: "jsdom",
    globals: true,
    // e2e/ holds Playwright specs (run via `npm run e2e`), not Vitest ones - keep the two runners
    // from fighting over the same files.
    exclude: ["e2e/**", "node_modules/**"],
  },
});
