import { Resvg } from "@resvg/resvg-js";
import {
  House,
  Heart,
  ClipboardList,
  UserRound,
  MapPin,
} from "lucide-vue-next";
import { renderToString } from "vue/server-renderer";
import { h } from "vue";
import fs from "node:fs";
for (const [name, icon] of Object.entries({
  home: House,
  favorites: Heart,
  orders: ClipboardList,
  mine: UserRound,
  pin: MapPin,
})) {
  for (const on of [true, false]) {
    let svg = await renderToString(
      h(icon, {
        size: 64,
        color: on || name === "pin" ? "#3268ff" : "#758198",
        "stroke-width": 1.8,
      }),
    );
    fs.writeFileSync(
      "../homestay-miniprogram/assets/" + name + (on ? "On" : "") + ".png",
      new Resvg(svg).render().asPng(),
    );
  }
}
fs.cpSync("../homestay-miniprogram/assets", "public/assets", {
  recursive: true,
});
