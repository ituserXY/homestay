const day = (i = 0, base = new Date()) => {
  let d = new Date(typeof base == "string" ? base + "T12:00:00" : base);
  d.setDate(d.getDate() + i);
  return [
    d.getFullYear(),
    String(d.getMonth() + 1).padStart(2, "0"),
    String(d.getDate()).padStart(2, "0"),
  ].join("-");
};
const now = () => day() + " " + new Date().toTimeString().slice(0, 8);
const uid = () => String(Date.now()) + Math.floor(Math.random() * 1000);
const img = (i) => "/assets/" + i + ".jpg";
const status = ["待支付", "待确认", "已确认", "已完成", "已取消", "已退款"];
const round = (x) => Math.round(x * 100) / 100;
function seed() {
  const categories = [
    "山野木屋",
    "湖畔别院",
    "设计师民宿",
    "亲子度假",
    "城市公寓",
  ].map((name, i) => ({ name, id: i + 1, sort: i + 1, state: "启用" }));
  const homestays = [
    "云栖山居 · 竹林小院",
    "洱海畔 · 听风别墅",
    "西湖隐舍 · 南山里",
    "白沙溪谷 · 森林木屋",
    "青岚 · 湖景度假别院",
    "漫屿 · 海岸公馆",
    "山间拾光",
    "溪畔花园",
    "朝阳小筑",
    "南风小院",
  ].map((name, i) => ({
    name,
    extra: [img(6 + (i % 3)), img(7 + (i % 2))],
    id: i + 1,
    owner: i % 3 ? "林远" : "陈晨",
    city: ["杭州", "大理", "杭州", "湖州", "大理", "厦门"][i % 6],
    address:
      ["龙井路", "环海西路", "南山路", "莫干山镇", "双廊镇", "环岛路"][i % 6] +
      (i + 8) +
      "号",
    lat: [30.23, 25.7, 30.24, 30.61, 25.91, 24.45][i % 6] + i / 1000,
    lng: [120.1, 100.16, 120.15, 119.87, 100.19, 118.15][i % 6],
    image: img([4, 0, 2, 1, 3, 5][i % 6]),
    category: categories[i % 5].name,
    facilities: "免费 WiFi、空调、停车场、早餐",
    intro:
      "推开窗，享受清晨的第一缕阳光。独立庭院与宽敞客厅，适合与家人朋友共度假期。周边有步道和本地餐馆。",
    state: i < 6 ? "已上架" : i < 9 ? "待审核" : "已下架",
  }));
  const rooms = homestays.flatMap((h) =>
    ["景观大床房", "庭院家庭套房"].map((name, i) => ({
      id: h.id * 10 + i,
      hid: h.id,
      name,
      image: img(6 + ((i + h.id) % 3)),
      bed: i ? "双床" : "大床",
      capacity: i ? 4 : 2,
      area: i ? 62 : 36,
      price: [398, 568, 680, 328, 488, 720][(h.id - 1) % 6] + i * 160,
      stock: 5,
      facilities: "独立卫浴、浴缸、空调",
      state: "启用",
    })),
  );
  const users = [
    "小满",
    "李晓雨",
    "陈宇",
    "王思远",
    "沈月",
    "陆川",
    "周悠悠",
    "林远",
    "陈晨",
    "苏然",
  ].map((name, i) => ({
    id: i + 1,
    name,
    phone: "1380000000" + i,
    role: i < 7 ? "普通用户" : i < 9 ? "房东" : "管理员",
    state: "启用",
    created: day(i - 56),
    avatar: img(11),
  }));
  let orders = [],
    payments = [];
  for (let d = 0; d < 61; d++) {
    let count =
      [16, 12, 9, 15, 7, 11, 8, 12, 7, 6, 12, 8, 9, 7][d % 14] + (d % 3);
    for (let j = 0; j < count; j++) {
      let i = orders.length,
        r =
          rooms[
            (((j % [6, 4, 5, 3, 6, 4, 5, 4, 5, 4, 3, 5, 4, 3][d % 14]) + d) %
              6) *
              2 +
              (i % 2)
          ],
        u =
          users[
            ((j % [7, 5, 6, 4, 5, 7, 4, 5, 6, 3, 6, 5, 4, 3][d % 14]) + d + 1) %
              7
          ],
        state =
          d < 2
            ? status[[1, 2, 0, 3, 4, 1, 2, 3][i % 8]]
            : i % 7
              ? "已完成"
              : "已取消",
        start = day(state === "已完成" ? -d - 2 : 2 - d),
        amount = r.price * (1 + (i % 2));
      let o = {
        id: "QY" + day(-d).replace(/-/g, "") + (1028 - j),
        created:
          day(-d) + " " + (19 - Math.floor(j / 2)) + ":" + (52 - (j % 2) * 30),
        user: u.id,
        name: u.name,
        phone: u.phone,
        hid: r.hid,
        rid: r.id,
        start,
        end: day(1 + (i % 2), start),
        guests: 2,
        amount,
        state,
        lines: Array.from({ length: 1 + (i % 2) }, (_, k) => ({
          date: day(k, start),
          price: r.price,
        })),
      };
      orders.push(o);
      if (["已完成", "已确认", "待确认"].includes(state))
        payments.push({
          id: "P" + o.id,
          oid: o.id,
          amount,
          method: "MOCK",
          created: o.created,
          finished: o.created,
          state: "成功",
        });
    }
  }
  return {
    version: 0,
    homestays,
    categories,
    rooms,
    orders,
    payments,
    users,
    calendar: {},
    rules: { earn: 1, ratio: 100, limit: 20 },
    favorites: [],
    claims: [],
    refunds: [],
    logs: [],
    sync: [],
    reviews: orders
      .filter((o) => o.state === "已完成")
      .slice(0, 18)
      .map((o, i) => ({
        id: i + 1,
        oid: o.id,
        hid: o.hid,
        name: o.name,
        score: i % 4 ? 5 : 4,
        content: [
          "环境安静，房间干净，早餐也很用心。",
          "景色很美，下次还会来！",
        ][i % 2],
        state: "公开",
        created: o.end,
      })),
    banners: [
      {
        id: 1,
        name: "山野出逃计划",
        image: img(1),
        hid: 4,
        sort: 1,
        state: "启用",
      },
      {
        id: 2,
        name: "遇见洱海的夏天",
        image: img(0),
        hid: 2,
        sort: 2,
        state: "启用",
      },
    ],
    coupons: [
      {
        id: 1,
        name: "新客专享券",
        kind: "满减",
        value: 50,
        min: 299,
        total: 100,
        limit: 1,
        start: day(-5),
        end: day(30),
        state: "启用",
      },
      {
        id: 2,
        name: "度假九折券",
        kind: "折扣",
        value: 90,
        min: 600,
        total: 50,
        limit: 1,
        start: day(-5),
        end: day(30),
        state: "启用",
      },
    ],
    points: [
      { id: 1, user: 1, delta: 1200, reason: "新用户奖励", created: now() },
    ],
    campaigns: [
      {
        id: 1,
        name: "山野漫游季",
        image: img(10),
        discount: 30,
        hid: 1,
        cid: 1,
        start: day(-2),
        end: day(14),
        state: "上线",
        intro: "活动期间预订指定民宿，每晚立减 30 元。",
      },
    ],
    messages: [
      {
        id: 1,
        user: 1,
        kind: "系统通知",
        content: "欢迎加入栖遇，您的新人积分已到账。",
        state: "已发送",
        created: now(),
      },
      {
        id: 2,
        user: 2,
        kind: "模拟短信",
        content: "预订成功提醒",
        state: "失败",
        created: now(),
      },
    ],
    chats: [
      {
        id: 1,
        user: 1,
        name: "小满",
        subject: "平台客服",
        agent: "待分配",
        state: "进行中",
        history: [{ text: "请问如何申请退款？", role: "用户", created: now() }],
      },
    ],
    channels: [
      {
        id: 1,
        name: "模拟旅行平台",
        external: "HT001",
        hid: 1,
        rid: 10,
        state: "启用",
      },
    ],
  };
}
const active = (x) =>
  ["启用", "上线"].includes(x.state) && x.start <= day() && x.end >= day();
function night(db, r, date) {
  const c = db.calendar[r.id + "_" + date] || {},
    wk = [0, 6].includes(new Date(date + "T12:00:00").getDay());
  const used = db.occupied
    ? db.occupied[r.id + "_" + date] || 0
    : db.orders.filter(
        (o) =>
          o.rid === r.id &&
          o.start <= date &&
          date < o.end &&
          status.slice(0, 3).includes(o.state),
      ).length;
  const promo = db.campaigns.find(
    (x) => active(x) && x.hid === r.hid && (!x.rid || x.rid === r.id),
  );
  const price = c.manual || c.holiday || (wk && c.weekend) || r.price,
    stock = c.stock == null ? r.stock : c.stock;
  return {
    date,
    price: Math.max(1, price - (promo?.discount || 0)),
    base: price,
    stock,
    used,
    left: c.stop ? 0 : Math.max(0, stock - used),
    min: c.min || 1,
    stop: !!c.stop,
  };
}
const balance = (db, user) =>
  db.points.reduce((v, p) => v + (p.user === user ? p.delta : 0), 0);
function notify(db, o, content) {
  db.messages.unshift({
    id: uid(),
    user: o.user,
    kind: "订单通知",
    oid: o.id,
    hid: o.hid,
    content: o.id + " " + content,
    state: "已发送",
    created: now(),
  });
}
function restore(db, o) {
  let claim = db.claims.find((c) => c.id === o.claim);
  if (claim) claim.state = "未使用";
  if (o.points) {
    db.points.unshift({
      id: uid(),
      user: o.user,
      delta: o.points,
      reason: "订单退回 " + o.id,
      created: now(),
    });
    o.returned = true;
  }
}
function transition(db, o, state) {
  if (state === "已完成")
    db.points.unshift({
      id: uid(),
      user: o.user,
      delta: Math.floor(o.amount * db.rules.earn),
      reason: "完成订单 " + o.id,
      created: now(),
    });
  if (state === "已退款" || state === "已取消") restore(db, o);
  o.state = state;
  notify(db, o, state);
}
module.exports = {
  seed,
  day,
  now,
  uid,
  img,
  status,
  night,
  active,
  balance,
  transition,
  notify,
  round,
};
