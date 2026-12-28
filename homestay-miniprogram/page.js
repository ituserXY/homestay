const {
  day,
  now,
  uid,
  status,
  active,
  night,
  round,
  balance,
  notify,
  transition,
} = require("./model");
const routes = require("./routes"),
  app = getApp();
const toast = (title) => wx.showToast({ title, icon: "none" });
function go(key, id) {
  const url = "/" + routes[key] + (id ? "?id=" + id : "");
  if (["home", "orders", "favorites", "mine"].includes(key))
    wx.switchTab({ url });
  else wx.navigateTo({ url });
}
function quote(d, user, r, p) {
  if (!r) return {};
  const lines = [];
  for (
    let date = p.start;
    date < p.end && lines.length <= 60;
    date = day(1, date)
  )
    lines.push(night(d, r, date));
  let issue =
    p.start < day() || !lines.length
      ? "请检查入住和离店日期"
      : lines.length > 60
        ? "最多预订 60 晚"
        : lines.some((n) => n.left < 1)
          ? "所选日期库存不足"
          : lines.some((n) => n.min > lines.length)
            ? "不满足最少入住晚数"
            : !Number.isInteger(+p.guests) ||
                +p.guests < 1 ||
                +p.guests > r.capacity
              ? "请检查入住人数"
              : "";
  const total = round(lines.reduce((a, n) => a + n.price, 0)),
    h = d.homestays.find((x) => x.id === r.hid);
  const choices = [{ name: "不使用优惠券", id: "", saving: 0 }];
  d.claims
    .filter((c) => c.user === user && c.state === "未使用")
    .forEach((c) => {
      const t = d.coupons.find((x) => x.id === c.cid);
      if (
        t &&
        active(t) &&
        t.min <= total &&
        (!t.hid || t.hid === h.id) &&
        (!t.category || t.category === h.category)
      )
        choices.push({
          id: c.id,
          name: t.name,
          saving: round(
            Math.min(
              total,
              t.kind === "折扣" ? total * (1 - t.value / 100) : t.value,
            ),
          ),
        });
    });
  const chosen = choices[p.coupon] || choices[0],
    rest = round(total - chosen.saving),
    points = p.use
      ? Math.min(
          balance(d, user),
          Math.floor(((rest * d.rules.limit) / 100) * d.rules.ratio),
        )
      : 0;
  return {
    lines,
    choices,
    chosen,
    points,
    issue,
    total,
    credit: round(points / d.rules.ratio),
    amount: round(rest - round(points / d.rules.ratio)),
  };
}
function collect(d, user, cid) {
  const t = d.coupons.find((x) => x.id === cid),
    a = d.claims.filter((c) => c.cid === cid);
  if (
    !t ||
    !active(t) ||
    a.length >= t.total ||
    a.filter((c) => c.user === user).length >= t.limit
  )
    throw Error("已领完、活动结束或已达到领取上限");
  d.claims.unshift({ id: uid(), cid, user, state: "未使用" });
}
function book(d, user, r, p) {
  const q = quote(d, user, r, p);
  if (q.issue) throw Error(q.issue);
  if (
    !r ||
    r.state !== "启用" ||
    !d.homestays.some((h) => h.id === r.hid && h.state === "已上架")
  )
    throw Error("房型已下架");
  if (!p.contact.trim() || !/^1\d{10}$/.test(p.phone))
    throw Error("请填写联系人和正确的手机号");
  if (q.chosen.id) d.claims.find((c) => c.id === q.chosen.id).state = "已使用";
  const id = "QY" + uid();
  if (q.points)
    d.points.unshift({
      id: uid(),
      user,
      delta: -q.points,
      reason: "预订抵扣 " + id,
      created: now(),
    });
  let o = {
    id,
    user,
    name: p.contact,
    phone: p.phone,
    hid: r.hid,
    rid: r.id,
    guests: p.guests,
    start: p.start,
    end: p.end,
    lines: q.lines,
    amount: q.amount,
    points: q.points,
    claim: q.chosen.id,
    saving: q.chosen.saving,
    created: now(),
    state: "待支付",
  };
  d.orders.unshift(o);
  notify(d, o, "预订成功，请模拟支付");
  return id;
}
function pay(d, o) {
  if (o.state !== "待支付" || d.payments.some((p) => p.oid === o.id)) return;
  d.payments.unshift({
    id: "P" + uid(),
    oid: o.id,
    created: now(),
    finished: now(),
    amount: o.amount,
    method: "MOCK",
    state: "成功",
  });
  transition(d, o, "待确认");
}
module.exports = {
  quote,
  collect,
  book,
  pay,
  register(key) {
    Page({
      data: {
        today: day(),
        start: day(1),
        end: day(2),
        guests: 1,
        limit: 6,
        tab: "全部",
        sort: 0,
        sorts: ["默认排序", "价格从低到高", "价格从高到低", "评分优先"],
        tabs: ["全部", ...status],
        score: 5,
        stars: [1, 2, 3, 4, 5],
        coupon: 0,
        use: false,
        mode: "账号登录",
        modes: ["账号登录", "注册", "短信登录"],
        list: false,
        phone: "",
        text: "",
        contact: "",
        reason: "",
        password: "",
        code: "",
        city: "",
        keyword: "",
        max: "",
        min: "",
        category: "",
        mine: false,
      },
      onLoad({ id } = {}) {
        this.id = id;
        this.key = key;

        if (key === "list") this.setData(app.filter || {});
        if (key === "booking") this.setData(app.dates || {});
      },
      onShow() {
        this.load();
        if (["chat", "activity", "order", "messages"].includes(key))
          this.timer = setInterval(
            () => this.load(),
            key === "activity" ? 1000 : 4000,
          );
      },
      onHide() {
        clearInterval(this.timer);
      },
      onUnload() {
        clearInterval(this.timer);
      },
      async load() {
        if (this.loading || this.data.busy) return;
        this.loading = true;
        try {
          await app.refresh();
          this.render();
        } catch (e) {
          toast(e.message);
        } finally {
          this.loading = false;
        }
      },
      onPullDownRefresh() {
        this.load().finally(() => wx.stopPullDownRefresh());
      },
      onReachBottom() {
        this.setData({ limit: this.data.limit + 6 });
        this.render();
      },
      render() {
        const d = app.db,
          p = this.data,
          id = this.id,
          u = d.users.find((x) => x.id === app.user && x.state === "启用"),
          user = u?.id || 0;
        if (!u && app.user) app.login(0);
        const house = (i) => d.homestays.find((h) => h.id === i),
          room = (i) => d.rooms.find((r) => r.id === i),
          fav = (i) => d.favorites.some((f) => f.user === user && f.hid === i);
        const patch = {
          demo: d.demo,
          wechatDemo: !d.wechat,
          u: u || null,
          offline: !app.online,
          ready: true,
        };
        if (
          [
            "home",
            "detail",
            "list",
            "map",
            "favorites",
            "activity",
            "search",
          ].includes(key)
        ) {
          const houses = d.homestays
            .filter((h) => h.state === "已上架")
            .map((h) => {
              const rooms = d.rooms.filter(
                  (r) => r.hid === h.id && r.state === "启用",
                ),
                reviews = d.reviews.filter(
                  (v) => v.hid === h.id && v.state === "公开",
                );
              return {
                ...h,
                gallery: [h.image, ...(h.extra || [])],
                rooms,
                reviews,
                score: reviews.length
                  ? (
                      reviews.reduce((a, b) => a + b.score, 0) / reviews.length
                    ).toFixed(1)
                  : "新店",
                price: Math.min(
                  ...rooms.map((r) => night(d, r, p.start).price),
                ),
                fav: fav(h.id),
              };
            })
            .filter((h) => h.rooms.length);
          let a = houses;
          if (key === "favorites") a = a.filter((h) => h.fav);
          if (key === "list") {
            a = a.filter(
              (h) =>
                h.city.includes(p.city) &&
                (h.name + h.address + h.facilities).includes(p.keyword) &&
                (!p.category || h.category === p.category) &&
                h.rooms.some(
                  (r) =>
                    r.capacity >= +p.guests &&
                    night(d, r, p.start).price >= +p.min &&
                    (!p.max || night(d, r, p.start).price <= +p.max),
                ),
            );
            if (+p.sort)
              a.sort((x, y) =>
                +p.sort === 3
                  ? (+y.score || 0) - (+x.score || 0)
                  : (x.price - y.price) * (+p.sort === 1 ? 1 : -1),
              );
          }
          if (key === "map") {
            if (!this.bounds)
              this.bounds = {
                southwest: { latitude: 30.05, longitude: 119.94 },
                northeast: { latitude: 30.41, longitude: 120.3 },
              };
            const b = this.bounds;
            patch.markers = houses.map((h) => ({
              id: h.id,
              latitude: h.lat,
              longitude: h.lng,
              iconPath: "/assets/pin.png",
              width: 32,
              height: 36,
              callout: {
                content: "¥" + h.price,
                display: "ALWAYS",
                padding: 5,
                borderRadius: 8,
                color: "#3268ff",
              },
            }));
            if (b)
              a = a.filter(
                (h) =>
                  h.lat >= b.southwest.latitude &&
                  h.lat <= b.northeast.latitude &&
                  h.lng >= b.southwest.longitude &&
                  h.lng <= b.northeast.longitude,
              );
          }
          const campaigns = d.campaigns.filter(active);
          if (key === "activity") {
            const event = campaigns.find((x) => x.id == id);
            a = a.filter((h) => h.id === event?.hid);
            patch.event = event || null;
            if (event) {
              let t = Math.max(
                0,
                Math.floor(
                  (new Date(day(1, event.end) + "T00:00:00") - Date.now()) /
                    1000,
                ),
              );
              patch.clock =
                Math.floor(t / 86400) +
                "天 " +
                (Math.floor(t / 3600) % 24) +
                "时 " +
                (Math.floor(t / 60) % 60) +
                "分 " +
                (t % 60) +
                "秒";
            }
          }
          const enabled = (a) =>
            a.filter((x) => x.state === "启用").sort((a, b) => a.sort - b.sort);
          Object.assign(patch, {
            houses: a.slice(0, p.limit),
            more: a.length > p.limit,
            h: houses.find((h) => h.id == id) || null,
            categories: enabled(d.categories),
            banners: enabled(d.banners).filter((b) =>
              houses.some((h) => h.id === b.hid),
            ),
            campaigns,
          });
        }
        if (["booking", "rooms"].includes(key)) {
          const r = room(+id);
          if (r) {
            Object.assign(patch, {
              r: { ...r, gallery: [r.image, ...(r.extra || [])] },
              h: house(r.hid),
              days: Array.from({ length: 31 }, (_, i) => night(d, r, day(i))),
              ...quote(d, user, r, p),
            });
          }
        }
        if (["order", "orders", "refund", "review"].includes(key)) {
          const list = d.orders
            .filter(
              (o) =>
                o.user === user &&
                user &&
                (p.tab === "全部" || o.state === p.tab),
            )
            .map((o) => ({
              ...o,
              h: house(o.hid) || o.homeInfo,
              r: room(o.rid) || o.roomInfo,
              reviewed: o.reviewed || d.reviews.some((v) => v.oid === o.id),
            }));
          Object.assign(patch, {
            orders: list.slice(0, p.limit),
            more: list.length > p.limit,
            o: list.find((x) => x.id === id) || null,
            refunds: d.refunds.filter(
              (f) => f.oid === id && list.some((o) => o.id === id),
            ),
          });
        }
        if (["profile", "booking"].includes(key) && u && !this.filled) {
          patch.contact = u.name;
          patch.phone = u.phone;
          this.filled = true;
        }
        const messages = d.messages.filter((m) => m.user === user && user);
        Object.assign(patch, {
          unread: messages.filter((m) => !m.read).length,
          pointsBalance: balance(d, user),
          rules: d.rules,
        });
        if (key === "messages") patch.messages = messages;
        if (key === "points")
          patch.ledger = d.points.filter((m) => m.user === user);
        if (key === "coupons") {
          patch.coupons = p.mine
            ? d.claims
                .filter((c) => c.user === user)
                .map((c) => {
                  const t = d.coupons.find((x) => x.id === c.cid);
                  return {
                    ...t,
                    scope: house(t.hid)?.name,
                    state:
                      c.state === "未使用" && !active(t) ? "已失效" : c.state,
                  };
                })
            : d.coupons.filter(active).map((t) => ({
                ...t,
                scope: house(t.hid)?.name,
                left: t.total - t.claimed,
              }));
        }
        if (["chat", "chats"].includes(key)) {
          patch.chats = d.chats.filter((c) => c.user === user);
          patch.chat = patch.chats.find((c) => c.id == id) || null;
        }
        this.setData(patch);
      },
      set(e) {
        const { field, value } = e.currentTarget.dataset;
        this.setData({ [field]: value ?? e.detail.value });
        this.render();
      },
      nav(e) {
        const { to, id } = e.currentTarget.dataset;
        go(to, id);
      },
      fallback(e) {
        this.setData({ [e.currentTarget.dataset.field]: "/assets/1.jpg" });
      },
      region(e) {
        if (e.type === "end" || e.detail.type === "end")
          wx.createMapContext("area", this).getRegion({
            success: (b) => {
              this.bounds = b;
              this.render();
            },
          });
      },
      marker(e) {
        go("detail", e.detail.markerId);
      },
      locate() {
        wx.getLocation({
          type: "gcj02",
          success: (r) => this.setData({ lat: r.latitude, lng: r.longitude }),
          fail: () => toast("请允许定位，或拖动地图选区"),
        });
      },
      direction(e) {
        let h = app.db.homestays.find(
          (x) => x.id == e.currentTarget.dataset.id,
        );
        wx.openLocation({
          latitude: h.lat,
          longitude: h.lng,
          name: h.name,
          address: h.address,
        });
      },
      search(e) {
        const p = this.data;
        if (p.max && +p.min > +p.max) return toast("价格范围有误");
        app.filter = {
          city: p.city,
          keyword: p.keyword,
          category: e.currentTarget.dataset.category || p.category,
          min: p.min,
          max: p.max,
          guests: p.guests,
        };
        go("list");
      },
      select(e) {
        const start = e.currentTarget.dataset.date;
        this.setData({ start, end: day(1, start) });
        this.render();
      },
      next() {
        const { start, end, guests, issue } = this.data;
        if (issue) return toast(issue);
        app.dates = { start, end, guests };
        go("booking", this.id);
      },
      async sms() {
        try {
          const r = await app.request("sms/send-code", {
            phone: this.data.phone,
          });
          wx.showModal({
            title: "模拟短信",
            content: "验证码 " + r.demoCode + "，5 分钟内有效",
            showCancel: false,
          });
        } catch (e) {
          toast(e.message);
        }
      },
      async act(e) {
        if (this.data.busy || this.loading) return;
        const { action, id } = e.currentTarget.dataset,
          p = this.data;
        if (!app.user && !["login", "demo", "wechat"].includes(action))
          return go("login");
        this.setData({ busy: true });
        try {
          if (
            ["pay", "cancel", "refund", "logout"].includes(action) &&
            !(await new Promise((resolve) =>
              wx.showModal({
                title: "请确认",
                content: {
                  pay: "模拟支付 ¥" + p.o?.amount + "，不会真实扣款",
                  cancel: "确认取消订单？",
                  refund: "申请全额模拟退款？",
                  logout: "退出当前账号？",
                }[action],
                success: (r) => resolve(r.confirm),
              }),
            ))
          )
            return;
          let after;
          const post = (path, body = {}) => app.request(path, body);
          const oid = this.id;
          switch (action) {
            case "logout":
              app.login(0);
              break;
            case "wechat":
            case "login":
            case "demo": {
              const session =
                action === "wechat"
                  ? await app.wechatLogin()
                  : action === "demo"
                    ? await post("auth/login", {
                        phone: "13800000000",
                        password: "123456",
                      })
                    : await post(
                        "auth/" +
                          {
                            账号登录: "login",
                            短信登录: "sms-login",
                            注册: "register",
                          }[p.mode],
                        { phone: p.phone, password: p.password, code: p.code },
                      );
              if (session.user.role !== "普通用户")
                throw Error("请使用住客账号");
              app.login(session.userId, session.token);
              after = () =>
                getCurrentPages().length > 1 ? wx.navigateBack() : go("mine");
              break;
            }
            case "profile":
              await app.request(
                "profile",
                { phone: p.phone, name: p.contact, code: p.code },
                "PUT",
              );
              break;
            case "favorite":
              await app.request(
                "favorites/" + id,
                {},
                p.h.fav ? "DELETE" : "POST",
              );
              break;
            case "claim":
              await post("coupons/" + id + "/claim");
              break;
            case "book": {
              if (p.issue) throw Error(p.issue);
              if (!this.requestId) this.requestId = uid();
              const query = Object.entries({
                start: p.start,
                end: p.end,
                guests: p.guests,
                claim: p.chosen.id,
                use: p.use,
              })
                .map(([k, v]) => k + "=" + encodeURIComponent(v))
                .join("&");
              const serverQuote = await app.request(
                "room-types/" + oid + "/quote?" + query,
              );
              if (serverQuote.amount !== p.amount) {
                await app.refresh(true);
                this.render();
                throw Error("报价已更新，请核对后再下单");
              }
              const o = await post("orders", {
                rid: +oid,
                start: p.start,
                end: p.end,
                guests: +p.guests,
                contact: p.contact,
                phone: p.phone,
                claim: p.chosen.id,
                use: p.use,
                expected: p.amount,
                requestId: this.requestId,
              });
              after = () =>
                wx.redirectTo({ url: "/" + routes.order + "?id=" + o.id });
              break;
            }
            case "pay":
              await post("orders/" + oid + "/mock-payment");
              break;
            case "cancel":
              await post("orders/" + oid + "/cancel");
              break;
            case "refund":
              await post("orders/" + oid + "/refund-requests", {
                reason: p.reason,
              });
              break;
            case "review":
              await post("reviews", { oid, score: p.score, content: p.text });
              after = () => wx.navigateBack();
              break;
            case "read":
              await app.request("notifications/all/read", {}, "PUT");
              break;
            case "consult": {
              const c = await post("support/conversations", {
                oid: p.o?.id,
                hid: p.h?.id,
              });
              after = () => go("chat", c.id);
              break;
            }
            case "send":
              await post("support/conversations/" + oid + "/messages", {
                text: p.text,
              });
              this.setData({ text: "" });
              break;
          }
          await app.refresh(true);
          this.render();
          if (after) after();
          else toast("操作成功");
        } catch (e) {
          toast(e.message);
          setTimeout(() => this.load(), 100);
        } finally {
          this.setData({ busy: false });
        }
      },
    });
  },
};
