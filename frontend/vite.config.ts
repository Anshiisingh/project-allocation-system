import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

export default defineConfig({
  plugins: [react()],
  // "npm run dev" serves the pages itself and passes API calls on to a running core-service.
  server: { proxy: { "/api": "http://localhost:8080" } },
  // The service only allows scripts and styles from its own files, so nothing may be inlined.
  build: { assetsInlineLimit: 0 },
  test: { environment: "jsdom" },
});
