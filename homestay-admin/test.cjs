const assert = require("node:assert/strict");
const path = require("node:path");
const root = path.resolve(__dirname, "../homestay-miniprogram");
const model = require(root + "/model.js");
const d = model.seed();
global.getApp = () => ({ db: d, user: 1, refresh: async () => {} });
global.wx = {
  showToast: (r) => {
    throw Error(r.title);
  },
};
global.window = {};
const { register, collect, quote, book, pay } = require(root + "/page.js");
const compiler = require("miniprogram-compiler");
const template = new Function("global", compiler.wxmlToJs(root))({});
assert.ok(compiler.wxssToJs(root).length);
const routes = require(root + "/routes.js");
for (const [key, route] of Object.entries(routes)) {
  let instance;
  global.Page = (p) => (instance = p);
  register(key);
  instance.setData = (x) => Object.assign(instance.data, x);
  instance.onLoad({
    id:
      { detail: 1, activity: 1, rooms: 10, booking: 10, chat: 1 }[key] ||
      d.orders.find((o) => o.user === 1).id,
  });
  instance.render();
  const tree = template(route + ".wxml")(instance.data);
  assert.ok(tree.children.length, key);
}
console.log("模板与页面数据通过", Object.keys(routes).length);
const r = d.rooms[0],
  p = {
    start: model.day(6),
    end: model.day(8),
    contact: "测试",
    phone: "13800000000",
    guests: 1,
    coupon: 1,
    use: true,
  };
collect(d, 1, 1);
assert.throws(() => collect(d, 1, 1));
const secondKey = "10_" + model.day(7);
d.calendar[secondKey] = { stock: 0 };
assert.throws(() => book(d, 1, r, p));
d.calendar[secondKey] = { stock: 1, manual: 580, holiday: 700 };
const q = quote(d, 1, r, p);
assert.equal(q.lines.length, 2);
assert.equal(q.lines[1].base, 580);
assert.equal(q.chosen.saving, 50);
const id = book(d, 1, r, p),
  o = d.orders.find((x) => x.id === id);
assert.equal(o.amount, q.amount);
assert.equal(model.night(d, r, model.day(7)).left, 0);
assert.throws(() => book(d, 1, r, p));
pay(d, o);
pay(d, o);
assert.equal(d.payments.filter((x) => x.oid === id).length, 1);
model.transition(d, o, "已退款");
assert.equal(model.balance(d, 1), 1200);
assert.equal(d.claims[0].state, "未使用");
assert.equal(model.night(d, r, model.day(7)).left, 1);
console.log("库存、报价、限领、支付、退款回退通过");
