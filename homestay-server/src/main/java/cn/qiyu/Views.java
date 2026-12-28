package cn.qiyu;

import static cn.qiyu.Row.*;

import java.math.*;
import java.time.*;
import java.util.*;
import java.util.stream.*;

class Views {
  final Data d;

  Views(Data data) {
    d = data;
  }

  boolean visible(String k, Row r) {
    if (d.admin()) return true;
    if (d.host())
      return switch (k) {
        case "homestays" -> d.owns(r.id());
        case "orders", "rooms", "calendar", "messages", "chats", "reviews" ->
            d.owns(r.get("hid"))
                || k.equals("calendar") && d.owns(d.get("rooms", r.s("rid")).get("hid"));
        case "payments", "refunds" -> d.involved(d.get("orders", r.s("oid")));
        case "categories", "rules" -> true;
        case "users" -> r.id().equals(d.actor.id());
        case "campaigns" -> r.active();
        default -> false;
      };
    return switch (k) {
      case "homestays" -> r.state("已上架");
      case "rooms" -> new Booking(d).live(r);
      case "reviews" -> r.state("公开") && d.get("homestays", r.s("hid")).state("已上架");
      case "calendar" -> new Booking(d).live(d.get("rooms", r.s("rid")));
      case "categories", "banners" -> r.state("启用");
      case "users" -> r.id().equals(d.actor.id());
      case "coupons", "rules" -> true;
      case "campaigns" -> r.active();
      case "favorites", "orders", "points", "claims", "chats" -> d.mine(r);
      case "messages" -> d.mine(r) && !r.is("kind", "模拟短信");
      case "payments", "refunds" -> d.mine(d.get("orders", r.s("oid")));
      default -> false;
    };
  }

  List<Row> rows(String k) {
    return d.stream(k)
        .filter(x -> visible(k, x))
        .map(
            x -> {
              if (d.admin() || d.host()) return x;
              Row v = new Row();
              v.putAll(x);
              if (k.equals("homestays"))
                v.keySet().removeAll(Set.of("reviewer", "reviewed", "opinion", "ownerId"));
              if (k.equals("reviews")) v.remove("oid");
              if (k.equals("orders")) {
                v.put("reviewed", d.stream("reviews").anyMatch(review -> review.is("oid", x.id())));
                Row home = d.get("homestays", x.s("hid")), room = d.get("rooms", x.s("rid"));
                v.put("homeInfo", of("name", home.s("name"), "image", home.s("image")));
                v.put("roomInfo", of("name", room.s("name")));
              }
              if (k.equals("coupons"))
                v.put("claimed", d.stream("claims").filter(c -> c.is("cid", x.id())).count());
              return v;
            })
        .toList();
  }

  List<Row> stats() {
    allow(d.admin() || d.host());
    var orders = rows("orders");
    List<Row> result = new ArrayList<>();
    for (int i = 59; i >= 0; i--) {
      String date = LocalDate.now().minusDays(i).toString();
      var os = orders.stream().filter(o -> o.s("created").startsWith(date)).toList();
      var income =
          os.stream()
              .filter(o -> o.state("待确认", "已确认", "已完成"))
              .map(o -> o.money("amount"))
              .reduce(BigDecimal.ZERO, BigDecimal::add);
      result.add(
          of(
              "date",
              date,
              "values",
              List.of(
                  income,
                  os.size(),
                  os.stream().map(x -> x.s("hid")).distinct().count(),
                  os.stream().map(x -> x.s("user")).distinct().count())));
    }
    return result;
  }

  Row state() {
    Row out = of("version", d.version, "rules", d.get("rules", 1));
    for (String k : Data.tables)
      if (!k.equals("rules") && !k.equals("calendar")) out.put(k, rows(k));
    Row calendar = new Row();
    for (Row c : rows("calendar")) calendar.put(c.id(), c);
    out.put("calendar", calendar);
    if (d.admin() || d.host()) out.put("statistics", stats());
    else {
      Row occupied = new Row();
      for (Row o : d.all("orders"))
        if (o.state("待支付", "待确认", "已确认"))
          o.date("start")
              .datesUntil(o.date("end"))
              .forEach(
                  date -> {
                    String k = o.s("rid") + "_" + date;
                    occupied.put(k, occupied.n(k) + 1);
                  });
      out.put("occupied", occupied);
    }
    return out;
  }

  Object list(String k, Row p) {
    var a =
        rows(k).stream()
            .filter(x -> p.s("state").isEmpty() || x.state(p.s("state")))
            .filter(x -> p.s("hid").isEmpty() || x.is("hid", p.s("hid")));
    if (k.equals("homestays"))
      a =
          a.filter(
              h ->
                  h.state("已上架")
                      && h.s("city").contains(p.s("city"))
                      && (h.s("name") + h.s("address")).contains(p.s("keyword"))
                      && (p.s("category").isEmpty() || h.is("category", p.s("category")))
                      && inBox(h, p)
                      && d.stream("rooms")
                          .anyMatch(
                              r ->
                                  r.is("hid", h.id())
                                      && r.state("启用")
                                      && r.n("capacity") >= p.n("guests")
                                      && r.n("price") >= p.n("min")
                                      && (p.n("max") == 0 || r.n("price") <= p.n("max"))));
    if (k.equals("coupons")) a = a.filter(Row::active);
    var list = a.toList();
    int size = p.containsKey("size") ? p.range("size", 1, 100) : 20,
        page = p.containsKey("page") ? p.range("page", 1, 100000) : 1;
    return of(
        "total",
        list.size(),
        "records",
        list.stream().skip((long) (page - 1) * size).limit(size).toList());
  }

  boolean inBox(Row h, Row p) {
    for (String k : List.of("minLat", "maxLat", "minLng", "maxLng"))
      if (p.containsKey(k)) {
        int delta = h.money(k.substring(3).toLowerCase()).compareTo(p.money(k));
        if (k.startsWith("min") ? delta < 0 : delta > 0) return false;
      }
    return true;
  }
}
