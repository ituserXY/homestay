package cn.qiyu;

import static cn.qiyu.Row.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.stream.*;
import org.springframework.jdbc.core.JdbcTemplate;

class Data {
  static final List<String> tables =
      List.of(
          "homestays categories rooms orders payments users calendar rules favorites claims refunds logs sync reviews banners coupons points campaigns messages chats channels"
              .split(" "));
  final JdbcTemplate sql;
  final ObjectMapper mapper;
  final long version;
  final Map<String, List<Row>> cache = new HashMap<>();
  final Map<String, Map<String, String>> originals = new HashMap<>();
  Row actor = new Row();

  Data(JdbcTemplate sql, ObjectMapper mapper, boolean lock) {
    this.sql = sql;
    this.mapper = mapper;
    version =
        sql.queryForObject(
            "select ver from revision where id=1" + (lock ? " for update" : ""), Long.class);
  }

  String json(Object o) {
    try {
      return mapper.writeValueAsString(o);
    } catch (Exception e) {
      throw new IllegalArgumentException(e);
    }
  }

  List<Row> all(String k) {
    check(tables.contains(k), "未知资源");
    return cache.computeIfAbsent(
        k,
        t -> {
          Map<String, String> old = new HashMap<>();
          originals.put(k, old);
          return sql.query(
              "select entity_id, body from hs_" + k + " order by seq desc",
              (rs, i) -> {
                String v = rs.getString(2);
                try {
                  Row r = mapper.readValue(v, Row.class);
                  old.put(rs.getString(1), json(r));
                  return r;
                } catch (Exception e) {
                  throw new IllegalStateException(e);
                }
              });
        });
  }

  Stream<Row> stream(String k) {
    return all(k).stream();
  }

  Row find(String k, Object id) {
    return stream(k).filter(x -> x.is("id", id)).findFirst().orElse(null);
  }

  Row get(String k, Object id) {
    Row r = find(k, id);
    check(r != null, "记录不存在");
    return r;
  }

  Row add(String k, Row r) {
    r.putIfAbsent("id", number());
    r.putIfAbsent("created", now());
    all(k).add(0, r);
    return r;
  }

  void flush() {
    boolean changed = false;
    for (String k : cache.keySet()) {
      Map<String, String> old = originals.get(k);
      List<Row> list = cache.get(k);
      for (int i = list.size() - 1; i >= 0; i--) {
        Row r = list.get(i);
        String v = json(r), prev = old.remove(r.id());
        if (v.equals(prev)) continue;
        if (prev == null)
          sql.update("insert into hs_" + k + "(entity_id,body) values(?,?)", r.id(), v);
        else sql.update("update hs_" + k + " set body=? where entity_id=?", v, r.id());
        changed = true;
      }
      for (String id : old.keySet()) {
        sql.update("delete from hs_" + k + " where entity_id=?", id);
        changed = true;
      }
    }
    if (changed) sql.update("update revision set ver=ver+1 where id=1");
  }

  boolean admin() {
    return actor.is("role", "管理员");
  }

  boolean host() {
    return actor.is("role", "房东");
  }

  boolean user() {
    return actor.is("role", "普通用户");
  }

  boolean owns(Object h) {
    Row r = find("homestays", h);
    return host() && r != null && r.is("ownerId", actor.id());
  }

  boolean mine(Row r) {
    return user() && r.is("user", actor.id());
  }

  boolean involved(Row o) {
    return admin() || mine(o) || owns(o.get("hid"));
  }

  Row log(String action) {
    return add(
        "logs",
        of("name", actor.s("name"), "role", actor.s("role"), "action", action, "uid", actor.id()));
  }

  int balance(Object id) {
    return stream("points").filter(x -> x.is("user", id)).mapToInt(x -> x.n("delta")).sum();
  }
}
