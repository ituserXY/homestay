import { chromium } from "playwright";
const b = await chromium.launch({ channel: "msedge" }),
  p = await b.newPage({ viewport: { width: 1440, height: 960 } });
p.on("pageerror", (e) => console.error(e.message));
await p.goto("http://localhost:5173");
await p.waitForTimeout(3200);
console.log((await p.locator("body").innerText()).slice(0, 320));
await p.screenshot({ path: "view.png" });
for (let role of ["admin", "landlord"]) {
  await p.evaluate((role) => (localStorage.role = role), role);
  await p.reload();
  await p.waitForTimeout(900);
  for (let a of await p.locator("nav a").all()) {
    await a.click();
    await p.waitForTimeout(150);
    console.log(p.url(), await p.locator("main h1").allTextContents());
  }
}
await b.close();
