import mini from "./mini-plugin.js";
import vue from "@vitejs/plugin-vue";
import fs from "node:fs";
const proxy = {
  "/api": "http://127.0.0.1:18080",
  "/uploads": "http://127.0.0.1:18080",
};
export default {
  build: { rollupOptions: { input: ["index.html", "guest.html"] } },
  plugins: [
    mini,
    vue(),
    {
      name: "model",
      resolveId(id) {
        if (id === "virtual:model") return "\0model.js";
      },
      load(id) {
        if (id === "\0model.js")
          return fs
            .readFileSync("../homestay-miniprogram/model.js", "utf8")
            .replace(/module\.exports\s*=/, "export ");
      },
    },
  ],
  server: { proxy, strictPort: true },
  preview: { proxy },
};
