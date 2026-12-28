package cn.qiyu;

import static cn.qiyu.Row.*;

import java.time.*;
import java.util.*;

class Manage {
  final Data d;
  final Booking b;

  Manage(Data data) {
    d = data;
    b = new Booking(d);
  }

  static final Map<String, String> fields =
      Map.of(
          "homestays",
          "name image city address lat lng category facilities intro",
          "rooms",
          "hid name image area bed capacity facilities price stock",
          "categories",
          "name sort",
          "banners",
          "name image hid sort",
          "coupons",
          "name kind value min total limit start end",
          "campaigns",
          "name image intro start end hid discount",
          "channels",
          "name external hid rid",
          "points",
          "user delta reason",
          "rules",
          "earn ratio limit");

  String image(String url) {
    check(url.matches("/(assets|uploads)/[a-zA-Z0-9_-]+[.](jpg|jpeg|png|webp)"), "图片地址错误");
    return url;
  }

  Row save(String k, Row p) {
    check(fields.containsKey(k), "资源不可编辑");
    boolean house = k.equals("homestays"), room = k.equals("rooms");
    allow(house || room ? d.host() : d.admin());
    if (k.equals("rules")) p.put("id", 1);
    boolean fresh = p.s("id").isBlank();
    Row r = fresh ? d.add(k, of("state", k.equals("campaigns") ? "下线" : "启用")) : d.get(k, p.id());
    if (!fresh && (house || room)) allow(d.owns(house ? r.id() : r.s("hid")));
    String old = r.s("name");
    int previousStock = r.n("stock");
    for (String field : fields.get(k).split(" ")) {
      Object v =
          switch (field) {
            case "hid", "rid", "user" ->
                d.get(
                        field.equals("hid") ? "homestays" : field.equals("rid") ? "rooms" : "users",
                        p.s(field))
                    .get("id");
            case "sort", "min", "stock", "discount" -> p.range(field, 0, 99999);
            case "area", "price", "total", "value" -> p.range(field, 1, 100000);
            case "capacity" -> p.range(field, 1, 50);
            case "delta" -> p.range(field, -100000, 100000);
            case "earn" -> p.range(field, 0, 100);
            case "limit" -> p.range(field, 1, 100);
            case "ratio" -> p.range(field, 1, 10000);
            case "lat", "lng" -> {
              double x = Double.parseDouble(p.s(field));
              check(Math.abs(x) <= (field.equals("lat") ? 90 : 180), "坐标错误");
              yield x;
            }
            case "start", "end" -> p.date(field).toString();
            case "image" -> image(p.s(field));
            default -> p.text(field, field.equals("intro") ? 600 : 100);
          };
      r.put(field, v);
    }
    if (r.containsKey("start")) check(!r.date("end").isBefore(r.date("start")), "日期区间错误");
    if (house || room) {
      if (p.get("extra") instanceof List<?> list) {
        check(list.size() <= 3, "附图过多");
        r.put("extra", list.stream().map(x -> image(x.toString())).toList());
      }
      if (house) {
        check(
            d.stream("categories").anyMatch(c -> c.state("启用") && c.is("name", r.s("category"))),
            "分类无效");
        r.with("owner", d.actor.s("name"), "ownerId", d.actor.get("id"), "state", "待审核");
      } else {
        allow(d.owns(r.get("hid")));
        if (!fresh && previousStock > r.n("stock")) {
          d.stream("orders")
              .filter(o -> o.is("rid", r.id()) && o.state("待支付", "待确认", "已确认"))
              .flatMap(o -> o.date("start").datesUntil(o.date("end")))
              .distinct()
              .forEach(
                  date -> {
                    Row n = b.night(r, date);
                    check(n.n("used") <= n.n("stock"), "库存不能低于已锁定数量");
                  });
        }
        check(
            d.stream("orders").noneMatch(o -> o.is("rid", r.id()) && !o.is("hid", r.s("hid"))),
            "已有订单不可更换民宿");
      }
    }
    switch (k) {
      case "categories" -> {
        check(d.stream(k).noneMatch(x -> x != r && x.is("name", r.s("name"))), "分类已存在");
        if (!fresh)
          for (String table : List.of("homestays", "coupons"))
            d.stream(table)
                .filter(x -> x.is("category", old))
                .forEach(x -> x.put("category", r.s("name")));
      }
      case "coupons" -> {
        check(r.is("kind", "满减") || r.is("kind", "折扣") && r.n("value") < 100, "折扣无效");
        r.with(
            "category",
            p.s("category"),
            "hid",
            p.s("hid").isBlank() ? null : d.get("homestays", p.s("hid")).get("id"));
      }
      case "campaigns" -> {
        r.with(
            "cid",
            p.s("cid").isBlank() ? null : d.get("coupons", p.s("cid")).get("id"),
            "rid",
            p.s("rid").isBlank() ? null : d.get("rooms", p.s("rid")).get("id"));
      }
      case "points" -> {
        allow(fresh);
        check(r.n("delta") != 0 && d.balance(r.s("user")) >= 0, "积分余额不足");
        r.remove("state");
      }
      case "channels" ->
          check(d.stream(k).noneMatch(x -> x != r && x.is("external", r.s("external"))), "渠道编码重复");
    }
    if (!r.s("rid").isEmpty()) check(d.get("rooms", r.s("rid")).is("hid", r.s("hid")), "房型不匹配");
    return r;
  }

  Row calendar(String id, Row p, boolean prices) {
    Row r = d.get("rooms", id);
    allow(d.owns(r.s("hid")));
    LocalDate start = p.date("start"), end = p.date("end");
    check(
        !start.isBefore(LocalDate.now())
            && !end.isBefore(start)
            && !end.isAfter(start.plusDays(365)),
        "日期区间错误");
    for (var date = start; !date.isAfter(end); date = date.plusDays(1)) {
      String key = id + "_" + date;
      Row c = d.find("calendar", key);
      if (c == null) c = d.add("calendar", of("id", key, "rid", r.get("id")));
      if (prices) {
        check(Set.of("manual", "holiday", "weekend").contains(p.s("type")), "规则错误");
        c.with(p.s("type"), p.range("value", 0, 99999), "min", p.range("min", 1, 30));
      } else {
        int stock = p.range("stock", 0, 99999);
        check(stock >= b.used(id, date), "库存小于已预订量");
        c.with("stock", stock, "stop", p.is("stop", true));
      }
    }
    return r;
  }

  Row channel(Row c, String action, String note) {
    allow(d.admin() && c.state("启用"));
    LocalDate date = LocalDate.now().plusDays(1);
    Row room = d.get("rooms", c.s("rid")), n = b.night(room, date);
    if (action.equals("导入")) {
      check(!note.isBlank() && note.length() <= 64, "外部订单编号错误");
      Row prior =
          d.stream("orders")
              .filter(x -> x.is("channelId", c.id()) && x.is("external", note))
              .findFirst()
              .orElse(null);
      if (prior != null) return prior;
      check(b.live(room) && n.n("left") > 0 && n.n("min") == 1, "该房型明日不可订");
      d.add(
          "orders",
          of(
              "id",
              "EXT" + key(),
              "channelId",
              c.id(),
              "external",
              note,
              "user",
              0,
              "name",
              "渠道住客",
              "source",
              c.s("name"),
              "hid",
              c.get("hid"),
              "rid",
              c.get("rid"),
              "state",
              "已确认",
              "amount",
              n.n("price"),
              "lines",
              List.of(n),
              "start",
              date.toString(),
              "end",
              date.plusDays(1).toString(),
              "guests",
              1));
    }
    return d.add(
        "sync",
        of(
            "name",
            c.s("name"),
            "external",
            c.s("external"),
            "state",
            "成功",
            "action",
            action.equals("导入") ? "导入 " + note : "明日余 " + n.n("left") + " 间 ¥" + n.n("price")));
  }

  Row action(String k, String id, String a, Row p) {
    Row r = d.get(k, id);
    String note = p.s("reason");
    switch (k) {
      case "orders" -> {
        return b.order(
            id,
            switch (a) {
              case "确认" -> "confirm";
              case "拒绝" -> "reject";
              case "完成" -> "complete";
              default -> throw new IllegalArgumentException();
            },
            p);
      }
      case "refunds" -> {
        check(Set.of("同意退款", "拒绝退款").contains(a), "操作错误");
        return b.refund(id, a.equals("同意退款"), p);
      }
      case "homestays" -> {
        if (a.equals("通过") || a.equals("驳回")) {
          allow(d.admin() && r.state("待审核"));
          r.with(
              "state",
              a.equals("通过") ? "已通过" : "已驳回",
              "opinion",
              p.text("reason", 300),
              "reviewer",
              d.actor.s("name"),
              "reviewed",
              now());
        } else if (a.equals("下架")) {
          allow((d.admin() || d.owns(id)) && r.state("已上架"));
          r.put("state", "已下架");
        } else if (a.equals("上架")) {
          allow(d.owns(id) && r.state("已通过", "已下架"));
          r.put("state", "已上架");
        } else {
          allow(a.equals("提交审核") && d.owns(id) && r.state("已驳回"));
          r.put("state", "待审核");
        }
      }
      case "messages" -> {
        allow(d.admin() || d.owns(r.get("hid")));
        if (a.equals("重试") && r.state("失败")) r.put("state", "已发送");
        else r.put("seen", true);
      }
      case "chats" -> {
        allow(d.admin() || d.owns(r.get("hid")));
        check(r.state("进行中"), "会话已关闭");
        if (a.equals("分配")) r.put("agent", p.text("reason", 40));
        else if (a.equals("关闭")) r.put("state", "已关闭");
        else throw new IllegalArgumentException();
      }
      case "campaigns" -> {
        allow(d.admin() && Set.of("上线", "下线").contains(a));
        r.put("state", a);
      }
      case "reviews" -> {
        allow(d.admin() && Set.of("公开", "隐藏").contains(a));
        r.put("state", a);
      }
      case "categories", "users", "channels", "coupons", "rooms", "banners" -> {
        allow(k.equals("rooms") ? d.owns(r.s("hid")) : d.admin());
        if (k.equals("channels") && Set.of("导入", "同步").contains(a)) return channel(r, a, note);
        check(Set.of("启用", "禁用").contains(a), "操作错误");
        if (k.equals("users")) {
          allow(!id.equals(d.actor.id()));
          d.sql.update("update credentials set epoch=epoch+1 where uid=?", id);
        }
        r.put("state", a);
      }
      default -> throw new IllegalArgumentException();
    }
    return r;
  }
}
