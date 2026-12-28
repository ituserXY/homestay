import { chromium } from "playwright";
import assert from "node:assert/strict";
const b = await chromium.launch({ channel: "msedge" });
const p = await b.newPage();
p.setDefaultTimeout(7000);
const errors = [];
p.on("pageerror", (e) => errors.push(e.message));
p.on("response", (r) => {
  if (r.status() >= 400) errors.push(r.url() + ":" + r.status());
});
try {
  for (const username of ["admin", "landlord"]) {
    await p.goto("http://localhost:5173/#/login");
    await p.locator('input[placeholder="账号"]').fill(username);
    await p.locator('input[placeholder="密码"]').fill("123456");
    await p.locator('button[type="submit"]').click();
    await p.waitForSelector("main .trend");
    const links = await p.locator("nav a").all();
    assert(links.length > 8);
    for (const a of links) {
      await a.click();
      await p.waitForSelector("main h1");
      console.log(p.url(), await p.locator("main h1").innerText());
    }
  }
  await p.goto("http://localhost:5173/guest.html");
  for (let t of [
    "我的",
    "登录 / 注册",
    "微信一键登录（演示）",
    "首页",
    "洱海畔 · 听风别墅",
    "查房预订",
  ])
    await p.getByText(t, { exact: true }).first().click();
  await p.locator(".sticky").click();
  await p.getByText("提交订单").waitFor();
  assert.deepEqual(errors, []);
  console.log("guest login, booking preview OK");
} catch (e) {
  console.error(errors, (await p.locator("body").innerText()).slice(0, 320));
  throw e;
} finally {
  await b.close();
}
