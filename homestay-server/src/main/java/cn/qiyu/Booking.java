package cn.qiyu;

import static cn.qiyu.Row.*;

import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

class Booking {
  final Data d;

  Booking(Data data) {
    d = data;
  }

  boolean live(Row r) {
    return r.state("启用") && d.get("homestays", r.get("hid")).state("已上架");
  }

  int used(Object rid, LocalDate date) {
    return (int)
        d.stream("orders")
            .filter(
                o ->
                    o.is("rid", rid)
                        && o.state("待支付", "待确认", "已确认")
                        && !o.date("start").isAfter(date)
                        && o.date("end").isAfter(date))
            .count();
  }

  Row night(Row room, LocalDate date) {
    Row c = d.find("calendar", room.id() + "_" + date);
    if (c == null) c = new Row();
    int price = room.n("price"),
        stock = c.containsKey("stock") ? c.n("stock") : room.n("stock"),
        used = used(room.id(), date);
    if (date.getDayOfWeek().getValue() > 5 && c.n("weekend") > 0) price = c.n("weekend");
    if (c.n("holiday") > 0) price = c.n("holiday");
    if (c.n("manual") > 0) price = c.n("manual");
    int off =
        d.stream("campaigns")
            .filter(
                x ->
                    x.active()
                        && x.is("hid", room.get("hid"))
                        && (x.s("rid").isEmpty() || x.is("rid", room.id())))
            .mapToInt(x -> x.n("discount"))
            .findFirst()
            .orElse(0);
    return of(
        "date",
        date.toString(),
        "base",
        price,
        "price",
        Math.max(1, price - off),
        "min",
        Math.max(1, c.n("min")),
        "stock",
        stock,
        "used",
        used,
        "stop",
        c.is("stop", true),
        "left",
        c.is("stop", true) ? 0 : Math.max(0, stock - used));
  }

  Row claim(Object id) {
    allow(d.user());
    Row c = d.get("coupons", id);
    check(c.active(), "优惠券未生效");
    var claimed = d.stream("claims").filter(x -> x.is("cid", id)).toList();
    check(
        claimed.size() < c.n("total") && claimed.stream().filter(d::mine).count() < c.n("limit"),
        "已领完或已达限额");
    return d.add("claims", of("cid", c.get("id"), "user", d.actor.get("id"), "state", "未使用"));
  }

  Row quote(Row p) {
    Row r = d.get("rooms", p.s("rid")), h = d.get("homestays", r.get("hid"));
    check(live(r), "房型未开放");
    LocalDate start = p.date("start"), end = p.date("end");
    long count = ChronoUnit.DAYS.between(start, end);
    check(!start.isBefore(LocalDate.now()) && count >= 1 && count <= 60, "日期无效");
    p.range("guests", 1, r.n("capacity"));
    var lines = start.datesUntil(end).map(x -> night(r, x)).toList();
    check(lines.stream().allMatch(n -> n.n("left") > 0 && n.n("min") <= count), "库存不足或未满足最少入住晚数");
    BigDecimal total = BigDecimal.valueOf(lines.stream().mapToInt(n -> n.n("price")).sum()),
        saving = BigDecimal.ZERO;
    if (!p.s("claim").isEmpty()) {
      Row claim = d.get("claims", p.s("claim"));
      allow(d.mine(claim));
      Row c = d.get("coupons", claim.s("cid"));
      check(
          claim.state("未使用")
              && c.active()
              && c.money("min").compareTo(total) <= 0
              && (c.s("hid").isEmpty() || c.is("hid", h.id()))
              && (c.s("category").isEmpty() || c.is("category", h.s("category"))),
          "优惠券不可用");
      saving =
          c.is("kind", "折扣")
              ? total.multiply(BigDecimal.valueOf(100 - c.n("value"), 2))
              : total.min(c.money("value"));
    }
    Row rules = d.get("rules", 1);
    BigDecimal rest = total.subtract(saving);
    int pts =
        p.is("use", true)
            ? Math.min(
                d.balance(d.actor.id()),
                rest.multiply(BigDecimal.valueOf((long) rules.n("ratio") * rules.n("limit"), 2))
                    .min(BigDecimal.valueOf(Integer.MAX_VALUE))
                    .intValue())
            : 0;
    BigDecimal credit =
        BigDecimal.valueOf(pts).divide(rules.money("ratio"), 2, RoundingMode.HALF_UP);
    return of(
        "hid",
        h.get("id"),
        "rid",
        r.get("id"),
        "start",
        start.toString(),
        "end",
        end.toString(),
        "guests",
        p.n("guests"),
        "lines",
        lines,
        "total",
        total,
        "saving",
        saving,
        "claim",
        p.s("claim"),
        "points",
        pts,
        "credit",
        credit,
        "amount",
        rest.subtract(credit));
  }

  Row create(Row p) {
    allow(d.user());
    String request = p.text("requestId", 80);
    Row prior =
        d.stream("orders")
            .filter(x -> d.mine(x) && x.is("requestId", request))
            .findFirst()
            .orElse(null);
    if (prior != null) return prior;
    Row q = quote(p);
    check(p.s("phone").matches("1[0-9]{10}"), "手机号不正确");
    if (p.containsKey("expected"))
      check(q.money("amount").compareTo(p.money("expected")) == 0, "价格已变化，请重新确认");
    Row o =
        d.add(
            "orders",
            q.with(
                "id",
                "QY" + key(),
                "requestId",
                request,
                "user",
                d.actor.get("id"),
                "name",
                p.text("contact", 40),
                "phone",
                p.s("phone"),
                "state",
                "待支付",
                "expires",
                System.currentTimeMillis() + 900000));
    if (!o.s("claim").isEmpty()) d.get("claims", o.s("claim")).put("state", "已使用");
    if (o.n("points") > 0) points(o, -o.n("points"), "预订抵扣");
    notice(o, "预订成功，请模拟支付");
    return o;
  }

  void points(Row o, int delta, String reason) {
    d.add("points", of("user", o.get("user"), "delta", delta, "reason", reason + " " + o.id()));
  }

  void notice(Row o, String content) {
    for (String kind : List.of("订单通知", "模拟短信"))
      d.add(
          "messages",
          of(
              "user",
              o.get("user"),
              "hid",
              o.get("hid"),
              "oid",
              o.id(),
              "kind",
              kind,
              "content",
              o.id() + " " + content,
              "state",
              "已发送"));
  }

  void close(Row o, String state) {
    if (!o.s("claim").isEmpty()) d.get("claims", o.s("claim")).put("state", "未使用");
    if (o.n("points") > 0) points(o, o.n("points"), "订单退回");
    o.put("state", state);
    notice(o, state);
  }

  boolean expired(Row o) {
    return o.state("待支付")
        && o.containsKey("expires")
        && Long.parseLong(o.s("expires")) <= System.currentTimeMillis();
  }

  Row order(String id, String action, Row p) {
    Row o = d.get("orders", id);
    if (List.of("confirm", "reject", "complete").contains(action)) allow(d.owns(o.get("hid")));
    else allow(d.mine(o));
    check(!o.is("refund", "待审核"), "退款审核中");
    switch (action) {
      case "mock-pay", "mock-payment" -> {
        if (d.stream("payments").anyMatch(x -> x.is("oid", id))) return o;
        check(o.state("待支付") && !expired(o), "订单不可支付");
        d.add(
            "payments",
            of(
                "id",
                "P" + key(),
                "oid",
                id,
                "amount",
                o.get("amount"),
                "finished",
                now(),
                "state",
                "成功",
                "method",
                "MOCK"));
        o.put("state", "待确认");
      }
      case "cancel" -> {
        check(o.state("待支付"), "已支付请申请退款");
        close(o, "已取消");
        return o;
      }
      case "refund-requests", "reject" -> {
        boolean reject = action.equals("reject");
        check(o.state("待确认") || !reject && o.state("已确认"), "无法退款");
        Row f =
            d.add(
                "refunds",
                of(
                    "id",
                    "R" + key(),
                    "oid",
                    id,
                    "amount",
                    o.get("amount"),
                    "reason",
                    p.text("reason", 300),
                    "state",
                    "待审核",
                    "method",
                    "MOCK"));
        o.put("refund", "待审核");
        if (reject) return refund(f.id(), true, p);
        notice(o, "已申请退款");
        return f;
      }
      case "confirm" -> {
        check(o.state("待确认"), "订单状态错误");
        o.put("state", "已确认");
      }
      case "complete" -> {
        check(o.state("已确认"), "订单状态错误");
        o.put("state", "已完成");
        if (o.n("user") != 0)
          points(
              o,
              o.money("amount")
                  .multiply(d.get("rules", 1).money("earn"))
                  .setScale(0, RoundingMode.DOWN)
                  .min(BigDecimal.valueOf(Integer.MAX_VALUE))
                  .intValueExact(),
              "完成订单");
      }
      default -> throw new IllegalArgumentException();
    }
    notice(o, o.s("state"));
    return o;
  }

  Row refund(String id, boolean approved, Row p) {
    Row f = d.get("refunds", id), o = d.get("orders", f.s("oid"));
    allow(d.admin() || d.owns(o.get("hid")));
    check(f.state("待审核") && o.is("refund", "待审核"), "已处理");
    f.with(
        "state",
        approved ? "已退款" : "已拒绝",
        "opinion",
        approved ? "通过" : p.text("reason", 300),
        "reviewer",
        d.actor.s("name"),
        "finished",
        now());
    o.put("refund", f.s("state"));
    if (approved) close(o, "已退款");
    else notice(o, "退款被拒绝 " + f.s("opinion"));
    return f;
  }

  Row review(Row p) {
    Row o = d.get("orders", p.s("oid"));
    allow(d.mine(o));
    check(o.state("已完成") && d.stream("reviews").noneMatch(v -> v.is("oid", o.id())), "仅已完成订单可评价一次");
    return d.add(
        "reviews",
        of(
            "hid",
            o.get("hid"),
            "oid",
            o.id(),
            "name",
            d.actor.s("name"),
            "score",
            p.range("score", 1, 5),
            "content",
            p.text("content", 500),
            "state",
            "公开"));
  }
}
