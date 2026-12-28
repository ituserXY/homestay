const { seed } = require("./model");
const server = "http://localhost:5173/demo";
App({
  // 正式联调时填写自有服务端的 HTTPS 登录接口。留空仅演示。
  wechatLoginUrl: "",
  async wechatLogin() {
    if (!this.wechatLoginUrl) return { userId: 1, token: "" };
    if (!wx.login || !this.wechatLoginUrl.startsWith("https://"))
      throw Error("请在微信内使用已配置的登录服务");
    const code = await new Promise((resolve, reject) => {
      const fail = () => reject(Error("微信登录失败，请重试"));
      wx.login({timeout: 8000, success: r => r.code ? resolve(r.code) : fail(), fail});
    });
    return new Promise((resolve, reject) => {
      const fail = () => reject(Error("登录服务不可用，请稍后重试"));
      wx.request({
        url: this.wechatLoginUrl, method: "POST", timeout: 8000, data: {code},
        success: r => {
          const session = r.data?.data;
          if (r.statusCode !== 200 || !session?.userId || typeof session.token !== "string" || !session.token) return fail();
          resolve({userId: session.userId, token: session.token});
        }, fail
      });
    });
  },
  db: wx.getStorageSync("offline") || seed(),
  user: wx.getStorageSync("guest") || 0,
  online: false,
  async refresh() {
    try {
      if (this.online && (await this.request("/version")) === this.db.version)
        return;
      this.db = await this.request("");
      this.online = true;
    } catch (e) {
      if (this.online) throw Error("本地服务连接中断");
    }
  },
  request(path, data) {
    return new Promise((resolve, reject) =>
      wx.request({
        url: server + path,
        method: data ? "POST" : "GET",
        data,
        timeout: 3500,
        success: (r) =>
          r.statusCode === 200
            ? resolve(r.data)
            : reject(Error("数据已变化，请刷新后重试")),
        fail: () => reject(Error("无法连接本地服务")),
      }),
    );
  },
  async commit(d) {
    if (this.online) this.db = await this.request("", d);
    else {
      wx.setStorageSync("offline", d);
      this.db = d;
    }
  },
  login(id, token = "") {
    wx.setStorageSync("wechatToken", token);
    this.user = id;
    wx.setStorageSync("guest", id);
  },
});

