const server = "http://localhost:5173";
App({
  user: wx.getStorageSync("sessionUser") || 0,
  token: wx.getStorageSync("sessionToken") || "",
  online: true,
  db: null,
  request(path, data, method = data ? "POST" : "GET") {
    return new Promise((resolve, reject) =>
      wx.request({
        url: server + "/api/" + path,
        method,
        data,
        timeout: 12000,
        header: {
          "Content-Type": "application/json",
          ...(this.token ? { Authorization: "Bearer " + this.token } : {}),
        },
        success: (r) => {
          if (r.statusCode === 401) this.login(0);
          if (r.statusCode === 200 && r.data.code === 200) resolve(r.data.data);
          else reject(Error(r.data?.message || "服务请求失败"));
        },
        fail: () => reject(Error("无法连接后端，请检查服务和地址")),
      }),
    );
  },
  async refresh(force = false) {
    if (!force && this.db) {
      try {
        if ((await this.request("version")) === this.db.version) return;
      } catch (e) {
        if (this.token) throw e;
      }
    }
    const token = this.token;
    let d;
    try {
      d = await this.request("state");
    } catch (e) {
      if (token && !this.token) d = await this.request("state");
      else throw e;
    }
    if (token !== this.token && this.token) return;
    for (const r of [
      ...d.homestays,
      ...d.rooms,
      ...d.banners,
      ...d.campaigns,
    ]) {
      const src = (x) => (x?.startsWith("/uploads/") ? server + x : x);
      r.image = src(r.image);
      if (r.extra) r.extra = r.extra.map(src);
    }
    this.db = d;
  },
  login(id, token = "") {
    this.user = id;
    this.token = token;
    wx.setStorageSync("sessionToken", token);
    wx.setStorageSync("sessionUser", id);
    if (this.db) this.db.version = -1;
  },
  async wechatLogin() {
    if (!this.db.wechat) {
      if (!this.db.demo) throw Error("微信登录未配置");
      return this.request("auth/login", {
        phone: "13800000000",
        password: "123456",
      });
    }
    if (!wx.login) throw Error("请在微信内登录");
    const code = await new Promise((resolve, reject) => {
      const fail = () => reject(Error("微信登录失败"));
      wx.login({
        timeout: 8000,
        success: (r) => (r.code ? resolve(r.code) : fail()),
        fail,
      });
    });
    return this.request("auth/wechat", { code });
  },
});
