package cn.qiyu;

import static cn.qiyu.Row.*;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import java.security.SecureRandom;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Component
class Auth {
  @Value("${app.secret}")
  String secret;

  @Value("${app.demo}")
  boolean demo;

  @Value("${app.admin-password}")
  String adminPass;

  @Value("${app.wx-id}")
  String wxId;

  @Value("${app.wx-secret}")
  String wxSecret;

  final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
  final SecureRandom random = new SecureRandom();

  record Code(String value, long until) {}

  final Map<String, Code> codes = new ConcurrentHashMap<>();
  final Map<String, Deque<Long>> attempts = new ConcurrentHashMap<>();

  synchronized void limit(String id, int max) {
    long time = System.currentTimeMillis();
    attempts.values().removeIf(q -> q.isEmpty() || q.getLast() < time - 60000);
    var q = attempts.computeIfAbsent(id, x -> new ArrayDeque<>());
    while (!q.isEmpty() && q.peek() < time - 60000) q.poll();
    check(q.size() < max, "操作频繁，请稍后重试");
    q.add(time);
  }

  String phone(Row p) {
    check(p.s("phone").matches("1[0-9]{10}"), "手机号不正确");
    return p.s("phone");
  }

  Row sms(Row p, String ip) {
    check(demo, "未配置短信服务");
    String phone = phone(p);
    limit("sms" + ip, 8);
    limit(phone, 1);
    codes.entrySet().removeIf(e -> e.getValue().until < System.currentTimeMillis());
    String code = String.valueOf(100000 + random.nextInt(900000));
    codes.put(phone, new Code(code, System.currentTimeMillis() + 300000));
    return of("demoCode", code);
  }

  void verify(Row p) {
    Code c = codes.remove(phone(p));
    check(
        c != null && c.until > System.currentTimeMillis() && c.value.equals(p.s("code")),
        "验证码错误或已过期");
  }

  void init(Data d) throws Exception {
    check(secret.length() >= 32, "JWT_SECRET 至少32位");
    if (!d.all("users").isEmpty()) return;
    if (demo) {
      String text =
          new ClassPathResource("seed.json")
              .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
      long offset =
          ChronoUnit.DAYS.between(
              LocalDate.parse(d.mapper.readTree(text).get("base").asText()), LocalDate.now());
      text =
          java.util.regex.Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}")
              .matcher(text)
              .replaceAll(m -> LocalDate.parse(m.group()).plusDays(offset).toString());
      var seed = d.mapper.readTree(text);
      for (String k : Data.tables) {
        if (k.equals("rules"))
          d.add(k, d.mapper.convertValue(seed.get(k), Row.class).with("id", 1));
        else for (var x : seed.get(k)) d.all(k).add(d.mapper.convertValue(x, Row.class));
      }
      String hash = encoder.encode("123456");
      for (Row u : d.all("users"))
        credentials(
            d,
            u,
            switch (u.id()) {
              case "10" -> "admin";
              case "8" -> "landlord";
              default -> u.s("phone");
            },
            hash,
            null);
    } else {
      check(adminPass.length() >= 12, "请设置 ADMIN_PASSWORD");
      credentials(
          d,
          d.add("users", of("name", "平台管理员", "role", "管理员", "state", "启用")),
          "admin",
          encoder.encode(adminPass),
          null);
      d.add("rules", of("id", 1, "earn", 1, "ratio", 100, "limit", 20));
    }
    d.flush();
  }

  void credentials(Data d, Row u, String login, String hash, String open) {
    d.sql.update(
        "insert into credentials(uid,login_name,password_hash,open_id) values(?,?,?,?)",
        u.id(),
        login,
        hash,
        open);
  }

  int epoch(Data d, String id) {
    return d.sql.queryForObject("select epoch from credentials where uid=?", Integer.class, id);
  }

  void authenticate(Data d, String header) {
    if (header == null || header.isBlank()) return;
    try {
      var token =
          JWT.require(Algorithm.HMAC256(secret))
              .withIssuer("qiyu")
              .build()
              .verify(header.substring(7));
      Row u = d.get("users", token.getSubject());
      if (header.startsWith("Bearer ")
          && u.state("启用")
          && token.getClaim("epoch").asInt() == epoch(d, u.id())) {
        d.actor = u;
        return;
      }
    } catch (RuntimeException ignored) {
    }
    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "登录已失效");
  }

  Row login(Data d, String mode, Row p, String ip) throws Exception {
    limit("login" + ip, 30);
    Row u;
    if (mode.equals("wechat")) {
      check(!wxId.isBlank() && !wxSecret.isBlank(), "未配置微信登录");
      var raw =
          RestClient.create()
              .get()
              .uri(
                  "https://api.weixin.qq.com/sns/jscode2session?appid={id}&secret={secret}&js_code={code}&grant_type=authorization_code",
                  wxId,
                  wxSecret,
                  p.text("code", 200))
              .retrieve()
              .body(String.class);
      String open = d.mapper.readTree(raw).path("openid").asText("");
      check(!open.isBlank(), "微信登录失败");
      var ids = d.sql.queryForList("select uid from credentials where open_id=?", Long.class, open);
      if (ids.isEmpty()) {
        u =
            d.add(
                "users",
                of(
                    "name",
                    "微信住客",
                    "role",
                    "普通用户",
                    "state",
                    "启用",
                    "phone",
                    "",
                    "avatar",
                    "/assets/11.jpg"));
        credentials(d, u, null, null, open);
      } else u = d.get("users", ids.get(0));
    } else if (mode.equals("register")) {
      String phone = phone(p), pwd = p.text("password", 64);
      check(
          pwd.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72 && pwd.length() >= 6,
          "密码至少6位");
      check(d.stream("users").noneMatch(x -> x.is("phone", phone)), "手机号已使用");
      boolean host = p.is("role", "LANDLORD");
      u =
          d.add(
              "users",
              of(
                  "name",
                  p.s("name").isEmpty() ? "新住客" : p.text("name", 40),
                  "phone",
                  phone,
                  "role",
                  host ? "房东" : "普通用户",
                  "state",
                  host ? "禁用" : "启用",
                  "avatar",
                  "/assets/11.jpg"));
      credentials(d, u, phone, encoder.encode(pwd), null);
      if (host) return of("pending", true);
    } else if (mode.equals("sms-login")) {
      verify(p);
      u =
          d.stream("users")
              .filter(x -> x.is("phone", p.s("phone")) && x.is("role", "普通用户"))
              .findFirst()
              .orElse(null);
    } else {
      String name = p.s("username").isBlank() ? p.s("phone") : p.s("username");
      var rows =
          d.sql.queryForList("select uid,password_hash from credentials where login_name=?", name);
      check(
          !rows.isEmpty()
              && encoder.matches(p.text("password", 72), (String) rows.get(0).get("password_hash")),
          "账号或密码错误");
      u = d.get("users", rows.get(0).get("uid"));
    }
    check(u != null && u.state("启用"), "账号不存在或未启用");
    String token =
        JWT.create()
            .withSubject(u.id())
            .withIssuer("qiyu")
            .withClaim("epoch", epoch(d, u.id()))
            .withExpiresAt(Instant.now().plusSeconds(86400))
            .sign(Algorithm.HMAC256(secret));
    return of("userId", u.get("id"), "token", token, "user", u);
  }
}
