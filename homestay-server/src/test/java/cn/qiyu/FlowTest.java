package cn.qiyu;

import static cn.qiyu.Row.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:qiyu;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1}",
      "spring.datasource.username=${TEST_DB_USER:sa}",
      "spring.datasource.password=${TEST_DB_PASSWORD:}",
      "app.secret=testing-only-never-use-this-key-outside-tests",
      "app.demo=true"
    })
class FlowTest {
  @Autowired TestRestTemplate client;

  Row call(String token, String verb, String path, Row body, int expected) {
    var h = new HttpHeaders();
    if (!token.isEmpty()) h.setBearerAuth(token);
    var res =
        client.exchange(
            "/api/" + path, HttpMethod.valueOf(verb), new HttpEntity<>(body, h), Row.class);
    assertEquals(expected, res.getStatusCode().value(), path + " " + res.getBody().s("message"));
    Row out = new Row();
    if (res.getBody().get("data") instanceof Map data) out.putAll(data);
    return out;
  }

  Row post(String t, String path, Row p) {
    return call(t, "POST", path, p, 200);
  }

  Row get(String t, String path) {
    return call(t, "GET", path, null, 200);
  }

  String token(String name) {
    return post("", "auth/login", of("username", name, "password", "123456")).s("token");
  }

  @Test
  void bookingRaceAndRefund() throws Exception {
    String host = token("landlord"),
        admin = token("admin"),
        guest = token("13800000000"),
        other = token("13800000001");
    String start = LocalDate.now().plusDays(38).toString(),
        end = LocalDate.now().plusDays(39).toString();
    Row stock = of("start", start, "end", start, "stock", 1);
    call(host, "PUT", "landlord/room-types/10/inventory", stock, 403);
    call(host, "PUT", "landlord/room-types/20/inventory", stock, 200);
    post(
        host,
        "landlord/room-types/20/price-rules",
        of("start", start, "end", start, "type", "manual", "value", 680, "min", 1));
    Row order =
        of(
            "rid",
            20,
            "start",
            start,
            "end",
            end,
            "guests",
            1,
            "contact",
            "测试",
            "phone",
            "13800000000",
            "amount",
            1,
            "requestId",
            key());
    var pool = Executors.newFixedThreadPool(2);
    try {
      var jobs =
          List.of(guest, other).stream()
              .map(
                  t ->
                      pool.submit(
                          () -> {
                            var h = new HttpHeaders();
                            h.setBearerAuth(t);
                            return client.postForEntity(
                                "/api/orders", new HttpEntity<>(order, h), Row.class);
                          }))
              .toList();
      var a = jobs.get(0).get();
      var b = jobs.get(1).get();
      assertEquals(Set.of(200, 400), Set.of(a.getStatusCode().value(), b.getStatusCode().value()));
      boolean first = a.getStatusCode().is2xxSuccessful();
      String winner = first ? guest : other, loser = first ? other : guest;
      Row saved = post(winner, "orders", order);
      assertEquals(680, saved.money("amount").intValueExact());
      String path = "orders/" + saved.id();
      call(loser, "GET", path, null, 403);
      call(loser, "POST", path + "/mock-payment", of(), 403);
      post(winner, path + "/mock-pay", of());
      post(winner, path + "/mock-payment", of());
      assertEquals(
          1,
          ((List<Map>) get(admin, "state").get("payments"))
              .stream().filter(x -> saved.id().equals(x.get("oid"))).count());
      Row f = post(winner, path + "/refund-requests", of("reason", "测试退款"));
      post(admin, "admin/refunds/" + f.id() + "/approve", of());
      assertEquals("已退款", get(winner, path).s("state"));
      Row next = post(loser, "orders", order);
      String suffix = next.id();
      post(loser, "orders/" + suffix + "/mock-payment", of());
      post(host, "landlord/orders/" + suffix + "/confirm", of());
      int balance = get(loser, "points/account").n("balance");
      post(host, "landlord/orders/" + suffix + "/complete", of());
      assertEquals(balance + 680, get(loser, "points/account").n("balance"));
      call(host, "POST", "landlord/orders/" + suffix + "/complete", of(), 400);
      Row review = of("oid", suffix, "score", 5, "content", "体验很好");
      post(loser, "reviews", review);
      call(loser, "POST", "reviews", review, 400);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void authAndScope() {
    String u = token("13800000000"), v = token("13800000001"), host = token("landlord");
    call(u, "GET", "admin/users", null, 403);
    call(host, "GET", "admin/users", null, 403);
    assertTrue(((List) get("", "state").get("orders")).isEmpty());
    Row c = post(u, "support/conversations", of("hid", 2));
    call(v, "POST", "support/conversations/" + c.id() + "/messages", of("text", "越权"), 403);
    post(host, "support/conversations/" + c.id() + "/messages", of("text", "欢迎"));
    String code = post("", "sms/send-code", of("phone", "13800000000")).s("demoCode");
    Row login = of("phone", "13800000000", "code", code);
    post("", "auth/sms-login", login);
    call("", "POST", "auth/sms-login", login, 400);
  }

  @Test
  void publishing() {
    String host = token("landlord"), admin = token("admin");
    Row p =
        of(
            "name",
            "新房源",
            "image",
            "/assets/1.jpg",
            "city",
            "杭州",
            "category",
            "山野木屋",
            "address",
            "测试路",
            "lat",
            30,
            "lng",
            120,
            "facilities",
            "WiFi",
            "intro",
            "院落");
    Row h = post(host, "landlord/homestays", p);
    call("", "GET", "homestays/" + h.id(), null, 403);
    call(host, "PUT", "landlord/homestays/" + h.id() + "/listing", of("action", "上架"), 403);
    post(
        host,
        "landlord/rooms",
        of(
            "hid",
            h.get("id"),
            "name",
            "客房",
            "image",
            "/assets/7.jpg",
            "area",
            38,
            "bed",
            "大床",
            "capacity",
            2,
            "facilities",
            "空调",
            "price",
            300,
            "stock",
            1));
    call(
        admin,
        "PUT",
        "admin/homestays/" + h.id() + "/audit",
        of("action", "通过", "reason", "已核实"),
        200);
    call(host, "PUT", "landlord/homestays/" + h.id() + "/listing", of("action", "上架"), 200);
    assertEquals(1, ((List) get("", "homestays/" + h.id()).get("rooms")).size());
  }

  @Test
  void marketing() {
    String u = token("13800000000"), admin = token("admin");
    Row c = post(u, "coupons/1/claim", of());
    call(u, "POST", "coupons/1/claim", of(), 400);
    LocalDate day = LocalDate.now().plusDays(12);
    Row body =
        of(
            "rid",
            30,
            "start",
            day.toString(),
            "end",
            day.plusDays(1).toString(),
            "guests",
            2,
            "contact",
            "测试",
            "phone",
            "13800000000",
            "requestId",
            key(),
            "claim",
            c.id(),
            "use",
            true);
    int initial = get(u, "points/account").n("balance");
    Row o = post(u, "orders", body);
    assertEquals(50, o.n("saving"));
    assertTrue(o.n("points") > 0);
    post(u, "orders/" + o.id() + "/cancel", of());
    assertEquals(initial, get(u, "points/account").n("balance"));
    Row imp = of("channelId", 1, "external", "TEST-001");
    post(admin, "mock-channel/orders/import", imp);
    post(admin, "mock-channel/orders/import", imp);
    assertEquals(
        1,
        ((List<Map>) get(admin, "state").get("orders"))
            .stream().filter(x -> "TEST-001".equals(x.get("external"))).count());
  }
}
