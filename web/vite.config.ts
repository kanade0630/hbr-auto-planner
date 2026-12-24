import { fileURLToPath, URL } from "node:url";

import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

const backendTarget = "http://localhost:8080";

export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: {
      "@": fileURLToPath(new URL("./src", import.meta.url)),
    },
  },
  server: {
    port: 5173,
    proxy: {
      "/api": {
        target: backendTarget,
        changeOrigin: true,
      },
      "/v3/api-docs": {
        target: backendTarget,
        changeOrigin: true,
      },
      "/swagger-ui": {
        target: backendTarget,
        changeOrigin: true,
      },
    },
  },
});
