import { defineConfig } from "vite";

// `vite` = live mode (API on :8080, Keycloak sign-in). `vite --mode demo` = in-browser sample data.
export default defineConfig({
  server: {
    port: 5173,
    strictPort: true,
    proxy: { "/api": { target: process.env.CVP_API_URL ?? "http://localhost:8080" } },
  },
  preview: { port: 5173, strictPort: true },
  build: { target: "es2022", chunkSizeWarningLimit: 900 },
});
