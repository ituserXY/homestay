import {
  createApp,
  h,
  ref,
  defineComponent,
  onMounted,
  onBeforeUnmount,
  watch,
} from "vue";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
import mini from "virtual:mini";
import "./guest.css";
const style = document.createElement("style");
style.textContent = mini.style;
document.head.appendChild(style);
const template = new Function("global", mini.code)({});
const stack = [],
  revision = ref(0),
  toast = ref(""),
  slide = ref(0);
let app, page, toastTimer, screen;
function open(url, replace = false, tab = false) {
  page?.onHide();
  if (tab) stack.length = 0;
  else if (replace) stack.pop();
  const [path, params] = url.slice(1).split("?");
  const key = Object.keys(mini.routes).find((k) => mini.routes[k] === path);
  native.register(key);
  page.path = path;
  stack.push(page);
  page.onLoad(Object.fromEntries(new URLSearchParams(params)));
  show();
}
function show() {
  page.onShow();
  revision.value++;
  if (screen) screen.scrollTop = 0;
}
const wx = {
  getStorageSync(k) {
    return JSON.parse(localStorage.getItem("wx-" + k) || "null");
  },
  setStorageSync(k, v) {
    localStorage.setItem("wx-" + k, JSON.stringify(v));
  },
  async request(o) {
    try {
      const r = await fetch(o.url.replace("http://localhost:5173", ""), {
        method: o.method,
        body: JSON.stringify(o.data),
        headers: o.header,
      });
      o.success({ data: await r.json(), statusCode: r.status });
    } catch {
      o.fail();
    }
  },
  switchTab: ({ url }) => open(url, false, true),
  navigateTo: ({ url }) => open(url),
  redirectTo: ({ url }) => open(url, true),
  navigateBack() {
    if (stack.length > 1) {
      stack.pop().onUnload();
      page = stack.at(-1);
      show();
    }
  },
  showToast({ title }) {
    toast.value = title;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => (toast.value = ""), 1800);
  },
  showModal(o) {
    if (o.showCancel === false) alert(o.content);
    else o.success({ confirm: confirm(o.content) });
  },
  getLocation(o) {
    navigator.geolocation.getCurrentPosition(
      (x) => o.success(x.coords),
      o.fail,
    );
  },
  openLocation(o) {
    window.open(
      "https://uri.amap.com/marker?position=" +
        o.longitude +
        "," +
        o.latitude +
        "&name=" +
        encodeURIComponent(o.name),
      "_blank",
      "noopener",
    );
  },
};
const modules = { "./routes": mini.routes };
for (const [i, text] of mini.files.entries()) {
  const module = { exports: {} };
  new Function(
    "require",
    "module",
    "App",
    "Page",
    "wx",
    "getApp",
    "getCurrentPages",
    text,
  )(
    (key) => modules[key],
    module,
    (a) => (app = a),
    (p) => {
      page = p;
      p.setData = function (data) {
        for (let [k, v] of Object.entries(data)) {
          const path = k.replace(/\[(\d+)\]/g, ".$1").split(".");
          let target = this.data;
          while (path.length > 1) target = target[path.shift()];
          target[path[0]] = v;
        }
        revision.value++;
      };
    },
    wx,
    () => app,
    () => stack,
  );
  modules[["./model", "./app", "./page"][i]] = module.exports;
}
const native = modules["./page"];
const MapView = defineComponent({
  props: ["options"],
  setup(props) {
    const el = ref();
    let map;
    onMounted(() => {
      map = L.map(el.value).setView(
        [props.options.latitude, props.options.longitude],
        11,
      );
      L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
        attribution: "© OpenStreetMap contributors",
      }).addTo(map);
      for (const m of props.options.markers)
        L.marker([m.latitude, m.longitude], {
          icon: L.icon({ iconUrl: m.iconPath, iconSize: [30, 34] }),
        })
          .bindTooltip(m.callout.content, { permanent: true })
          .on("click", () => page.marker({ detail: { markerId: m.id } }))
          .addTo(map);
      function update() {
        const b = map.getBounds();
        page.bounds = {
          southwest: { latitude: b.getSouth(), longitude: b.getWest() },
          northeast: { latitude: b.getNorth(), longitude: b.getEast() },
        };
        page.render();
      }
      map.on("moveend", update);
      update();
    });
    watch(
      () => props.options.latitude,
      () => map.setView([props.options.latitude, props.options.longitude], 13),
    );
    onBeforeUnmount(() => map?.remove());
    return () => h("div", { class: "mapview", ref: el });
  },
});
function node(n) {
  if (!n || typeof n !== "object") return String(n ?? "");
  const t = n.tag.slice(3),
    a = n.attr || {},
    kids = n.children.map(node);
  if (a.hidden) return null;
  const data = Object.fromEntries(
    Object.entries(a)
      .filter(([k]) => k.startsWith("data-"))
      .map(([k, v]) => [k.slice(5), v]),
  );
  const call = (name, value) =>
    page[name]({ currentTarget: { dataset: data }, detail: { value } });
  const props = { class: a.class, disabled: a.disabled };
  if (a.bindtap) props.onClick = () => call(a.bindtap);
  if (t === "map") return h(MapView, { options: a });
  if (t === "image")
    return h("img", {
      ...props,
      src: a.src,
      onError: () => {
        if (a.binderror && a.src !== "/assets/1.jpg") call(a.binderror);
      },
    });
  if (t === "swiper") return h("div", props, [kids[slide.value % kids.length]]);
  if (t === "swiper-item") return h(t, props, kids);
  if (t === "picker")
    return h(
      "label",
      {
        onClick: (e) => {
          if (a.mode === "date" && e.target.tagName !== "INPUT")
            e.currentTarget.querySelector("input")?.showPicker?.();
        },
      },
      [
        ...kids,
        a.mode === "date"
          ? h("input", {
              type: "date",
              value: a.value,
              min: a.start,
              onChange: (e) => call(a.bindchange, e.target.value),
            })
          : h(
              "select",
              {
                value: page.data[data.field],
                onChange: (e) => call(a.bindchange, +e.target.value),
              },
              (a.range || []).map((v, i) =>
                h("option", { value: i }, a.rangeKey ? v[a.rangeKey] : v),
              ),
            ),
      ],
    );
  if (t === "switch")
    return h("input", {
      type: "checkbox",
      checked: a.checked,
      onChange: (e) => call(a.bindchange, e.target.checked),
    });
  if (["input", "textarea"].includes(t))
    return h(t, {
      ...props,
      placeholder: a.placeholder,
      value: a.value ?? page.data[data.field],
      maxlength: a.maxlength,
      type: a.password ? "password" : a.type,
      onInput: (e) => call(a.bindinput, e.target.value),
    });
  return h({ text: "span", button: "button" }[t] || "div", props, kids);
}
open("/" + mini.routes.home);
setInterval(() => slide.value++, 4500);
createApp({
  render() {
    revision.value;
    const tab = mini.tabs.some((t) => t.pagePath === page.path);
    return [
      h("header", [
        stack.length > 1 ? h("span", { onClick: wx.navigateBack }, "‹") : null,
        mini.titles[page.path],
      ]),
      h(
        "main",
        {
          key: page.path,
          ref: (e) => (screen = e),
          onScroll: (e) => {
            const el = e.target;
            if (
              page.data.more &&
              el.scrollHeight - el.scrollTop - el.clientHeight < 30
            )
              page.onReachBottom();
          },
        },
        [node(template(page.path + ".wxml")(page.data))],
      ),
      tab
        ? h(
            "footer",
            mini.tabs.map((t) => {
              const active = t.pagePath === page.path;
              return h(
                "div",
                {
                  class: active ? "link" : "",
                  onClick: () => open("/" + t.pagePath, false, true),
                },
                [
                  h("img", {
                    src: "/" + (active ? t.selectedIconPath : t.iconPath),
                  }),
                  t.text,
                ],
              );
            }),
          )
        : null,
      toast.value ? h("aside", toast.value) : null,
    ];
  },
}).mount("#guest");
