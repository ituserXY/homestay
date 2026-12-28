import fs from "node:fs";
import path from "node:path";
import { createRequire } from "node:module";
const require = createRequire(import.meta.url);
const root = path.resolve("../homestay-miniprogram");
const read = (p) =>
  fs.readFileSync(path.join(root, p), "utf8").replace(/^\uFEFF/, "");
export default {
  name: "wx-preview",
  resolveId(id) {
    if (id === "virtual:mini") return "\0mini.js";
  },
  load(id) {
    if (id !== "\0mini.js") return;
    const routes = require(root + "/routes.js"),
      cfg = JSON.parse(read("app.json"));
    const titles = Object.fromEntries(
      cfg.pages.map((p) => [
        p,
        JSON.parse(read(p + ".json")).navigationBarTitleText,
      ]),
    );
    const code = require("miniprogram-compiler").wxmlToJs(root);
    const style = read("app.wxss")
      .replace(/([\d.]+)rpx/g, (_, n) => n / 2 + "px")
      .replace(/\bimage\b/g, "img")
      .replace(/\bmap\b/g, ".mapview");
    return (
      "export default " +
      JSON.stringify({
        titles,
        routes,
        code,
        style,
        tabs: cfg.tabBar.list,
        files: ["model", "app", "page"].map((f) => read(f + ".js")),
      })
    );
  },
};
