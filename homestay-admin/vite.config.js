import mini from "./mini-plugin.js";
import vue from "@vitejs/plugin-vue";
import fs from "node:fs";
import { createRequire } from "node:module";
const model = createRequire(import.meta.url)(
  "../homestay-miniprogram/model.js",
);
const path = ".demo.json";
function connect(server) {
  server.middlewares.use("/demo", async (req, res) => {
    res.setHeader("Content-Type", "application/json");
    res.setHeader("Cache-Control", "no-store");
    try {
      let db = fs.existsSync(path)
        ? JSON.parse(fs.readFileSync(path))
        : model.seed();
      if (req.method === "POST") {
        let body = "";
        req.setEncoding("utf8");
        for await (const chunk of req) body += chunk;
        const data = JSON.parse(body);
        db = fs.existsSync(path) ? JSON.parse(fs.readFileSync(path)) : db;
        if (data.version !== db.version) res.statusCode = 409;
        else {
          db = data;
          db.version++;
        }
      }
      if (!fs.existsSync(path) || req.method === "POST")
        fs.writeFileSync(path, JSON.stringify(db));
      res.end(JSON.stringify(req.url.includes("version") ? db.version : db));
    } catch {
      res.statusCode = 400;
      res.end("{}");
    }
  });
}
export default {
  build: { rollupOptions: { input: ["index.html", "guest.html"] } },
  plugins: [
    mini,
    vue(),
    {
      name: "demo",
      configureServer: connect,
      configurePreviewServer: connect,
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
  server: { watch: { ignored: ["**/.demo.json"] } },
};
