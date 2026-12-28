package cn.qiyu;

import static cn.qiyu.Row.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import javax.imageio.*;
import javax.imageio.stream.ImageInputStream;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@SpringBootApplication
@EnableScheduling
@RestController
@RequestMapping("/api")
public class Application implements ApplicationRunner {
  public static void main(String[] args) {
    SpringApplication.run(Application.class, args);
  }

  final JdbcTemplate sql;
  final ObjectMapper mapper;
  final Auth auth;

  public Application(JdbcTemplate sql, ObjectMapper mapper, Auth auth) {
    this.sql = sql;
    this.mapper = mapper;
    this.auth = auth;
  }

  @Transactional
  public void run(ApplicationArguments args) throws Exception {
    auth.init(new Data(sql, mapper, true));
  }

  @Scheduled(initialDelay = 30000, fixedDelay = 30000)
  @Transactional
  public void expire() {
    Data d = new Data(sql, mapper, true);
    Booking b = new Booking(d);
    d.stream("orders").filter(b::expired).forEach(x -> b.close(x, "已取消"));
    d.flush();
  }

  Data data(HttpServletRequest req, boolean lock) {
    Data d = new Data(sql, mapper, lock);
    auth.authenticate(d, req.getHeader("Authorization"));
    return d;
  }

  Row ok(Object o) {
    return of("code", 200, "message", "成功", "data", o);
  }

  @GetMapping("/health")
  public Row health() {
    return ok(of("database", sql.queryForObject("select 1", Integer.class), "demo", auth.demo));
  }

  @GetMapping("/version")
  public Row version(HttpServletRequest req) {
    return ok(data(req, false).version);
  }

  @GetMapping("/state")
  @Transactional(readOnly = true)
  public Row state(HttpServletRequest req) {
    Data d = data(req, false);
    return ok(
        new Views(d)
            .state()
            .with("demo", auth.demo, "wechat", !auth.wxId.isBlank() && !auth.wxSecret.isBlank()));
  }

  @GetMapping("/auth/me")
  public Row me(HttpServletRequest req) {
    Data d = data(req, false);
    allow(!d.actor.isEmpty());
    return ok(d.actor);
  }

  @PostMapping("/auth/{mode:login|register|wechat|sms-login}")
  @Transactional
  public Row login(@PathVariable String mode, @RequestBody Row p, HttpServletRequest req)
      throws Exception {
    Data d = new Data(sql, mapper, true);
    Row result = auth.login(d, mode, p, req.getRemoteAddr());
    d.flush();
    return ok(result);
  }

  @PostMapping("/sms/send-code")
  @Transactional
  public Row code(@RequestBody Row p, HttpServletRequest req) {
    Row code = auth.sms(p, req.getRemoteAddr());
    Data d = new Data(sql, mapper, true);
    d.add(
        "messages",
        of(
            "kind",
            "模拟短信",
            "content",
            "验证码发送至 " + p.s("phone").replaceAll("^(...)(....)", "$1****"),
            "state",
            "已发送"));
    d.flush();
    return ok(code);
  }

  @PostMapping("/files/images")
  public Row upload(@RequestParam MultipartFile file, HttpServletRequest req) throws Exception {
    Data d = data(req, false);
    allow(d.host() || d.admin());
    Path folder = Path.of("public/uploads");
    Files.createDirectories(folder);
    String name = key() + ".png";
    try (ImageInputStream in = ImageIO.createImageInputStream(file.getInputStream())) {
      var readers = ImageIO.getImageReaders(in);
      check(readers.hasNext(), "图片无效");
      var r = readers.next();
      try {
        r.setInput(in);
        check(
            List.of("JPEG", "PNG").contains(r.getFormatName().toUpperCase())
                && (long) r.getWidth(0) * r.getHeight(0) <= 12000000,
            "请使用1200万像素以内的PNG或JPEG");
        ImageIO.write(r.read(0), "png", folder.resolve(name).toFile());
      } finally {
        r.dispose();
      }
    }
    return ok(of("url", "/uploads/" + name));
  }

  @GetMapping({
    "/categories",
    "/homestays",
    "/homestays/map",
    "/room-types",
    "/campaigns",
    "/coupons/available",
    "/favorites",
    "/orders/my",
    "/notifications",
    "/support/conversations",
    "/points/account",
    "/points/transactions",
    "/refunds/my",
    "/admin/{resource}",
    "/landlord/{resource}",
    "/admin/homestays/pending",
    "/admin/statistics/overview",
    "/landlord/statistics/overview"
  })
  @Transactional(readOnly = true)
  public Row list(HttpServletRequest req, @RequestParam Map<String, String> params) {
    Data d = data(req, false);
    Views v = new Views(d);
    Row p = new Row();
    p.putAll(params);
    String[] path = req.getRequestURI().split("/");
    String k = path[2];
    if (k.equals("admin") || k.equals("landlord")) {
      allow(k.equals("admin") ? d.admin() : d.host());
      k = path[3];
      if (k.equals("statistics")) return ok(v.stats());
      if (path.length > 4) p.put("state", "待审核");
    } else if (!List.of("categories", "homestays", "room-types", "campaigns", "coupons")
        .contains(k)) allow(d.user());
    if (k.equals("points") && path[3].equals("account"))
      return ok(of("balance", d.balance(d.actor.id()), "rules", d.get("rules", 1)));
    k =
        switch (k) {
          case "room-types" -> "rooms";
          case "notifications" -> "messages";
          case "support" -> "chats";
          default -> k;
        };
    if (path[2].equals("admin") && k.equals("homestays"))
      return ok(
          v.rows(k).stream().filter(h -> p.s("state").isEmpty() || h.state(p.s("state"))).toList());
    return ok(v.list(k, p));
  }

  @GetMapping({
    "/homestays/{id}",
    "/homestays/{id}/reviews",
    "/orders/{id}",
    "/room-types/{id}/calendar",
    "/room-types/{id}/quote",
    "/support/conversations/{id}/messages"
  })
  @Transactional(readOnly = true)
  public Row detail(
      @PathVariable String id, @RequestParam Map<String, String> params, HttpServletRequest req) {
    Data d = data(req, false);
    Views v = new Views(d);
    Booking b = new Booking(d);
    String path = req.getRequestURI();
    if (path.startsWith("/api/orders/")) {
      Row o = d.get("orders", id);
      allow(d.involved(o));
      return ok(o);
    }
    if (path.contains("conversations")) {
      Row c = d.get("chats", id);
      allow(d.involved(c));
      return ok(c.get("history"));
    }
    if (path.contains("homestays")) {
      Row h = d.get("homestays", id);
      allow(v.visible("homestays", h));
      if (path.endsWith("reviews"))
        return ok(v.rows("reviews").stream().filter(r -> r.is("hid", id)).toList());
      return ok(
          of(
              "homestay",
              v.rows("homestays").stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow(),
              "rooms",
              v.rows("rooms").stream().filter(r -> r.is("hid", id)).toList()));
    }
    Row r = d.get("rooms", id);
    allow(v.visible("rooms", r));
    Row p = new Row();
    p.putAll(params);
    if (path.endsWith("quote")) {
      allow(d.user());
      return ok(b.quote(p.with("rid", id)));
    }
    LocalDate start = p.containsKey("start") ? p.date("start") : LocalDate.now(),
        end = p.containsKey("end") ? p.date("end") : start.plusDays(31);
    check(end.isAfter(start) && !end.isAfter(start.plusDays(366)), "日期区间错误");
    return ok(start.datesUntil(end).map(x -> b.night(r, x)).toList());
  }

  @RequestMapping(
      value = {
        "/profile",
        "/favorites/{id}",
        "/orders",
        "/orders/{id}/{op}",
        "/reviews",
        "/coupons/{id}/claim",
        "/notifications/{id}/read",
        "/support/conversations",
        "/support/conversations/{id}/messages",
        "/room-types",
        "/mock-channel/orders/import",
        "/admin/{entity}",
        "/landlord/{entity}",
        "/admin/{entity}/{id}",
        "/landlord/{entity}/{id}",
        "/admin/{entity}/{id}/{op}",
        "/landlord/{entity}/{id}/{op}"
      },
      method = {RequestMethod.POST, RequestMethod.PUT, RequestMethod.DELETE})
  @Transactional
  public Row write(
      HttpServletRequest req,
      @RequestBody(required = false) Row body,
      @PathVariable(required = false) String id,
      @PathVariable(required = false) String op) {
    Data d = data(req, true);
    allow(!d.actor.isEmpty());
    Row p = body == null ? new Row() : body;
    String[] parts = req.getRequestURI().split("/");
    String resource = parts[2];
    Booking b = new Booking(d);
    Manage m = new Manage(d);
    Row result;
    if (!req.getMethod().equals("DELETE") || resource.equals("favorites")) {
      switch (resource) {
        case "admin", "landlord", "room-types" -> {
          allow(resource.equals("admin") ? d.admin() : d.host());
          String k = resource.equals("room-types") ? "rooms" : parts[3];
          if (k.equals("room-types")) k = "rooms";
          if (op == null) {
            p.remove("id");
            if (id != null) p.put("id", id);
            result = m.save(k, p);
          } else
            result =
                switch (op) {
                  case "inventory", "price-rules" -> {
                    allow(k.equals("rooms"));
                    yield m.calendar(id, p, op.equals("price-rules"));
                  }
                  case "confirm", "reject", "complete" -> {
                    if (k.equals("refunds") && op.equals("reject")) yield b.refund(id, false, p);
                    allow(k.equals("orders"));
                    yield b.order(id, op, p);
                  }
                  case "approve", "reject-refund" -> {
                    allow(k.equals("refunds"));
                    yield b.refund(id, op.equals("approve"), p);
                  }
                  case "action", "audit", "listing", "status" ->
                      m.action(k, id, p.text("action", 20), p);
                  default -> throw new IllegalArgumentException();
                };
        }
        case "mock-channel" -> {
          allow(d.admin());
          result = m.channel(d.get("channels", p.s("channelId")), "导入", p.text("external", 64));
        }

        case "support" -> {
          if (id == null) {
            allow(d.user());
            String subject = "平台客服";
            Object hid = null;
            if (!p.s("oid").isEmpty()) {
              Row o = d.get("orders", p.s("oid"));
              allow(d.mine(o));
              hid = o.get("hid");
              subject = o.id();
            } else if (!p.s("hid").isEmpty()) {
              Row h = d.get("homestays", p.s("hid"));
              allow(h.state("已上架"));
              hid = h.get("id");
              subject = h.s("name");
            }
            Row c =
                of(
                    "user",
                    d.actor.get("id"),
                    "name",
                    d.actor.s("name"),
                    "subject",
                    subject,
                    "hid",
                    hid,
                    "state",
                    "进行中",
                    "agent",
                    "待分配",
                    "history",
                    new ArrayList<>());
            result =
                d.stream("chats")
                    .filter(
                        x ->
                            d.mine(x)
                                && x.state("进行中")
                                && x.is("subject", c.s("subject"))
                                && x.is("hid", c.s("hid")))
                    .findFirst()
                    .orElseGet(() -> d.add("chats", c));
          } else {
            result = d.get("chats", id);
            allow(d.involved(result));
            check(result.state("进行中"), "会话已关闭");
            ((List<Object>) result.get("history"))
                .add(
                    of(
                        "text",
                        p.text("text", 500),
                        "role",
                        d.user() ? "用户" : d.actor.s("name"),
                        "created",
                        now()));
            if (!d.user())
              d.add(
                  "messages",
                  of(
                      "user",
                      result.get("user"),
                      "kind",
                      "客服回复",
                      "state",
                      "已发送",
                      "content",
                      "您有新的客服回复"));
          }
        }
        default -> {
          allow(d.user());
          Object uid = d.actor.get("id");
          result =
              switch (resource) {
                case "profile" -> {
                  String phone = auth.phone(p);
                  if (!d.actor.is("phone", phone)) {
                    auth.verify(p);
                    check(d.stream("users").noneMatch(x -> x.is("phone", phone)), "手机号已绑定");
                    d.sql.update("update credentials set login_name=? where uid=?", phone, uid);
                  }
                  yield d.actor.with("name", p.text("name", 40), "phone", phone);
                }
                case "favorites" -> {
                  Row h = d.get("homestays", id);
                  boolean remove = req.getMethod().equals("DELETE");
                  check(remove || h.state("已上架"), "已下架");
                  d.all("favorites").removeIf(x -> d.mine(x) && x.is("hid", id));
                  yield remove
                      ? new Row()
                      : d.add("favorites", of("user", uid, "hid", h.get("id")));
                }
                case "coupons" -> b.claim(id);
                case "orders" -> {
                  if (id == null && !p.containsKey("requestId")) p.put("requestId", key());
                  yield id == null ? b.create(p) : b.order(id, op, p);
                }
                case "reviews" -> b.review(p);
                case "notifications" -> {
                  d.stream("messages")
                      .filter(x -> d.mine(x) && (id.equals("all") || x.id().equals(id)))
                      .forEach(x -> x.put("read", true));
                  yield new Row();
                }
                default -> throw new IllegalArgumentException();
              };
        }
      }
    } else throw new IllegalArgumentException();
    if (!d.user())
      d.log(req.getRequestURI() + " " + p.s("action") + " " + result.id() + " " + p.s("reason"));
    d.flush();
    return ok(result);
  }

  @RestControllerAdvice
  static class Errors {
    @ExceptionHandler(Exception.class)
    ResponseEntity<Row> error(Exception e) {
      int status =
          e instanceof ResponseStatusException x
              ? x.getStatusCode().value()
              : e instanceof org.springframework.dao.DataAccessException ? 500 : 400;
      if (status == 500) org.slf4j.LoggerFactory.getLogger(Application.class).error("数据访问异常", e);
      return ResponseEntity.status(status)
          .body(
              of(
                  "code",
                  status,
                  "message",
                  e instanceof ResponseStatusException x
                      ? x.getReason()
                      : status == 500 ? "数据服务暂不可用" : "参数或请求格式不正确"));
    }
  }
}
