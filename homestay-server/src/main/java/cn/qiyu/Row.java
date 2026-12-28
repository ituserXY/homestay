package cn.qiyu;

import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class Row extends LinkedHashMap<String, Object> {
  static Row of(Object... args) {
    return new Row().with(args);
  }

  Row with(Object... args) {
    for (int i = 0; i < args.length; i += 2) put((String) args[i], args[i + 1]);
    return this;
  }

  String s(String k) {
    return get(k) == null ? "" : get(k).toString().trim();
  }

  String id() {
    return s("id");
  }

  boolean is(String k, Object v) {
    return s(k).equals(String.valueOf(v));
  }

  boolean state(String... a) {
    return Arrays.asList(a).contains(s("state"));
  }

  int n(String k) {
    return s(k).isEmpty() ? 0 : Integer.parseInt(s(k));
  }

  BigDecimal money(String k) {
    return s(k).isEmpty() ? BigDecimal.ZERO : new BigDecimal(s(k));
  }

  String text(String k, int max) {
    String t = s(k);
    check(!t.isBlank() && t.length() <= max, "请检查 " + k);
    return t;
  }

  int range(String k, int min, int max) {
    int v = n(k);
    check(!s(k).isEmpty() && v >= min && v <= max, "数值超出范围 " + k);
    return v;
  }

  LocalDate date(String k) {
    return LocalDate.parse(s(k));
  }

  boolean active() {
    return state("启用", "上线")
        && !date("start").isAfter(LocalDate.now())
        && !date("end").isBefore(LocalDate.now());
  }

  static void check(boolean ok, String msg) {
    if (!ok) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
  }

  static void allow(boolean ok) {
    if (!ok) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权操作此资源");
  }

  static String now() {
    return LocalDateTime.now().withNano(0).toString().replace('T', ' ');
  }

  static String key() {
    return UUID.randomUUID().toString().replace("-", "").substring(0, 20);
  }

  static long number() {
    return java.util.concurrent.ThreadLocalRandom.current().nextLong(100000000L, 2000000000L);
  }
}
