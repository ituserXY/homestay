<script setup>
import { ref, computed } from "vue";
import { useRoute } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { Search, Plus, RotateCcw } from "lucide-vue-next";
import { api, useDB, admin, me } from "./store";
import { columns, labels, forms, ranges } from "./schema";
import {
  now,
  day,
  uid,
  transition,
  balance,
  night,
  notify,
} from "virtual:model";
const { k, title } = defineProps(["k", "title"]),
  s = useDB(),
  route = useRoute();
const db = computed(() => s.db),
  own = (id) => s.houses.some((h) => h.id === id);
const rows = computed(() => {
  const a = s.db[k];
  if (admin.value) return a;
  if (k === "orders") return s.orders;
  if (["payments", "refunds"].includes(k))
    return a.filter((p) => s.orders.some((o) => o.id === p.oid));
  return a.filter((r) => own(r.hid));
});
const cols = columns[k].split(" "),
  page = ref(1),
  q = ref(""),
  state = ref(""),
  search = ref(""),
  selected = ref(""),
  date = ref([]),
  period = ref([]),
  mode = ref(""),
  form = ref({}),
  detailId = ref(route.query.id),
  reply = ref("");
const item = computed(() => rows.value.find((r) => r.id === detailId.value));
const editable =
  forms[k] && (admin.value ? !["rooms", "homestays"].includes(k) : true);
const fields = computed(() => forms[mode.value]?.split(" ") || []);
const options = computed(() => ({
  hid: s.houses,
  rid: s.db.rooms.filter((r) => r.hid === form.value.hid),
  cid: s.db.coupons,
  category: s.db.categories
    .filter((c) => c.state === "启用")
    .map((c) => ({ id: c.name, name: c.name })),
  kind: ["满减", "折扣"].map((name) => ({ id: name, name })),
  user: s.db.users.filter((x) => x.role === "普通用户"),
}));
function label(f) {
  return (
    (k === "orders"
      ? { name: "联系人", start: "入住日期", end: "离店日期", id: "订单编号" }[
          f
        ]
      : null) ||
    (mode.value === "rules" && f === "limit" ? "最高抵扣 (%)" : labels[f]) ||
    f
  );
}
function display(f, r) {
  if (f === "stats") {
    const a = s.db.claims.filter((c) => c.cid === r.id);
    return a.length + " / " + a.filter((c) => c.state === "已使用").length;
  }
  if (f === "rid") return s.db.rooms.find((x) => x.id === r.rid)?.name;
  if (["hid", "cid", "user"].includes(f))
    return options.value[f].find((x) => x.id === r[f])?.name || "—";
  return (["amount", "price"].includes(f) ? "¥" : "") + (r[f] ?? "—");
}
const filtered = computed(() =>
  rows.value.filter(
    (r) =>
      (!selected.value || r.state === selected.value) &&
      (!period.value?.length ||
        (r.created.slice(0, 10) >= period.value[0] &&
          r.created.slice(0, 10) <= period.value[1])) &&
      cols.some((f) =>
        String(display(f, r))
          .toLowerCase()
          .includes(search.value.toLowerCase()),
      ),
  ),
);
function query(reset = false) {
  if (reset) {
    state.value = q.value = "";
    date.value = [];
  }
  selected.value = state.value;
  search.value = q.value.trim();
  period.value = date.value;
  page.value = 1;
}
function edit(r = {}, type = k) {
  form.value = JSON.parse(JSON.stringify(r));
  mode.value = type;
}
async function upload(e, extra = false) {
  const file = e.target.files[0];
  if (!file) return;
  const formData = new FormData();
  formData.append("file", file);
  const { url } = await api.post("/api/files/images", formData);
  if (extra) (form.value.extra ||= []).push(url);
  else form.value.image = url;
}
const warn = (m) => ElMessage.warning(m);
async function save() {
  const f = form.value,
    d = s.db,
    t = mode.value;
  for (const key of fields.value) {
    if (
      (k === "coupons" && ["category", "hid"].includes(key)) ||
      (k === "campaigns" && ["rid", "cid"].includes(key))
    )
      continue;
    if (f[key] == null || !String(f[key]).trim())
      return warn("请填写" + label(key));
  }
  if (f.start > f.end) return warn("请检查日期区间");
  if (f.kind === "折扣" && f.value > 99) return warn("折后百分比应为 1 到 99");
  if (t === "points" && (!f.delta || balance(d, f.user) + f.delta < 0))
    return warn("请检查调整数量和账户余额");
  if (await s.save(t + (f.id ? "/" + f.id : ""), f, f.id ? "put" : "post"))
    mode.value = "";
}
function actions(r) {
  if (k === "homestays")
    return admin.value
      ? r.state === "待审核"
        ? ["通过", "驳回"]
        : r.state === "已上架"
          ? ["下架"]
          : []
      : r.state === "已上架"
        ? ["下架"]
        : ["已通过", "已下架"].includes(r.state)
          ? ["上架"]
          : r.state === "已驳回"
            ? ["提交审核"]
            : [];
  if (k === "orders" && !admin.value && r.refund !== "待审核")
    return r.state === "待确认"
      ? ["确认", "拒绝"]
      : r.state === "已确认"
        ? ["完成"]
        : [];
  if (k === "refunds" && r.state === "待审核") return ["同意退款", "拒绝退款"];
  if (k === "messages")
    return r.state === "失败" ? ["重试"] : r.seen ? [] : ["已读"];
  if (k === "reviews") return [r.state === "公开" ? "隐藏" : "公开"];
  if (k === "campaigns") return [r.state === "上线" ? "下线" : "上线"];
  if (k === "chats") return r.state === "进行中" ? ["分配", "关闭"] : [];
  if (k === "channels" && r.state === "启用") return ["同步", "导入", "禁用"];
  if (["启用", "禁用"].includes(r.state))
    return [r.state === "启用" ? "禁用" : "启用"];
  return [];
}
async function action(a, row) {
  const version = s.db.version;
  let note = "";
  try {
    if (["通过", "驳回", "拒绝", "拒绝退款", "分配", "导入"].includes(a))
      note = (
        await ElMessageBox.prompt(
          a === "分配"
            ? "接待人姓名"
            : a === "导入"
              ? "模拟外部订单号（导入明日一晚）"
              : "请填写处理意见",
          a,
          { inputPattern: /\S/, inputErrorMessage: "必填" },
        )
      ).value;
    else
      await ElMessageBox.confirm(
        "确认" + a + "「" + (row.name || row.id) + "」？",
        title,
        { type: "warning" },
      );
  } catch {
    return;
  }
  const d = s.db,
    r = d[k].find((x) => x.id === row.id);
  if (version !== d.version || !actions(r).includes(a))
    return warn("数据已更新，请重试");
  await s.save(k + "/" + r.id + "/action", { action: a, reason: note });
}
async function send() {
  if (
    reply.value.trim() &&
    (await s.save("/api/support/conversations/" + item.value.id + "/messages", {
      text: reply.value,
    }))
  )
    reply.value = "";
}
</script>
<template>
  <div class="heading">
    <h1>{{ title }}</h1>
    <i /><el-button v-if="k === 'points'" @click="edit(db.rules, 'rules')"
      >积分规则</el-button
    ><el-button v-if="editable" type="primary" @click="edit()"
      ><Plus :size="16" />{{ k === "points" ? "调整积分" : "新增" }}</el-button
    >
  </div>
  <div class="panel">
    <div class="row filters">
      <el-input
        v-model="q"
        @keyup.enter="query()"
        clearable
        placeholder="输入关键词搜索"
        style="width: 230px"
      /><el-select
        v-if="cols.includes('state')"
        v-model="state"
        clearable
        placeholder="全部状态"
        style="width: 145px"
        ><el-option
          v-for="v in [...new Set(rows.map((r) => r.state))]"
          :value="v" /></el-select
      ><el-date-picker
        v-if="cols.includes('created')"
        type="daterange"
        v-model="date"
        value-format="YYYY-MM-DD"
        start-placeholder="开始日期"
        end-placeholder="结束日期"
        style="max-width: 300px"
      /><el-button type="primary" @click="query()"
        ><Search :size="15" />查询</el-button
      ><el-button @click="query(true)"><RotateCcw :size="15" />重置</el-button>
    </div>
    <el-table
      :data="filtered.slice((page - 1) * 10, page * 10)"
      empty-text="暂无符合条件的记录"
      ><el-table-column
        v-for="f in cols"
        :label="label(f)"
        :min-width="
          ['id', 'oid', 'created', 'hid', 'action', 'content'].includes(f)
            ? 178
            : f === 'image'
              ? 80
              : 116
        "
        show-overflow-tooltip
        ><template #default="{ row }"
          ><img v-if="f === 'image'" :src="row.image" /><span
            v-else-if="f === 'state'"
            class="tag"
            :class="{
              t0: row.state.startsWith('待'),
              t3: ['启用', '已完成', '已上架', '成功'].includes(row.state),
            }"
            >{{ row.state }}</span
          ><template v-else>{{ display(f, row) }}</template></template
        ></el-table-column
      >
      <el-table-column
        label="操作"
        fixed="right"
        :width="k === 'channels' ? 260 : 210"
        ><template #default="{ row }"
          ><el-button link type="primary" @click="detailId = row.id">{{
            k === "chats" ? "会话" : "详情"
          }}</el-button
          ><el-button
            v-if="editable && k !== 'points'"
            link
            type="primary"
            @click="edit(row)"
            >编辑</el-button
          ><el-button
            v-for="a in actions(row)"
            link
            :type="
              ['拒绝', '禁用', '下架', '驳回', '拒绝退款'].includes(a)
                ? 'danger'
                : 'primary'
            "
            @click="action(a, row)"
            >{{ a }}</el-button
          ></template
        ></el-table-column
      ></el-table
    >
    <el-pagination
      v-model:current-page="page"
      layout="total, prev, pager, next"
      :total="filtered.length"
    />
  </div>
  <el-dialog
    :model-value="!!mode"
    @close="mode = ''"
    width="min(540px,95vw)"
    :title="mode === 'rules' ? '积分规则' : title"
    ><el-form label-width="135px"
      ><el-form-item v-for="f in fields" :label="label(f)">
        <el-select
          v-if="options[f]"
          v-model="form[f]"
          filterable
          clearable
          @change="f === 'hid' && (form.rid = null)"
          :placeholder="
            (k === 'coupons' && ['category', 'hid'].includes(f)) ||
            (k === 'campaigns' && ['rid', 'cid'].includes(f))
              ? '不限 / 可选'
              : '请选择'
          "
          ><el-option v-for="o in options[f]" :label="o.name" :value="o.id"
        /></el-select>
        <el-input-number
          v-else-if="ranges[f]"
          v-model="form[f]"
          :min="ranges[f][0]"
          :max="ranges[f][1]"
          :precision="['lat', 'lng'].includes(f) ? 6 : 0" />
        <el-date-picker
          v-else-if="['start', 'end'].includes(f)"
          v-model="form[f]"
          value-format="YYYY-MM-DD" />
        <template v-else-if="f === 'image'"
          ><img v-if="form.image" :src="form.image" width="85" /><input
            type="file"
            accept="image/*"
            @change="upload($event)" />
          <div v-if="['homestays', 'rooms'].includes(k)">
            <div v-for="(url, i) in form.extra">
              <img :src="url" width="85" /><el-button
                link
                type="danger"
                @click="form.extra.splice(i, 1)"
                >移除</el-button
              >
            </div>
            <small>附加图片（最多 3 张）</small
            ><input
              type="file"
              accept="image/*"
              :disabled="form.extra?.length >= 3"
              @change="upload($event, true)"
            /></div
        ></template>
        <el-input
          v-else
          v-model="form[f]"
          :type="f === 'intro' ? 'textarea' : 'text'"
          :maxlength="f === 'intro' ? 600 : 80" /></el-form-item
    ></el-form>
    <template #footer
      ><el-button @click="mode = ''">取消</el-button
      ><el-button type="primary" @click="save">保存</el-button></template
    ></el-dialog
  >
  <el-drawer
    :model-value="!!item"
    @close="detailId = null"
    :title="title + '详情'"
    size="min(480px,95vw)"
    ><template v-if="item"
      ><div
        v-for="f in Object.keys(item).filter((x) => labels[x] || x === 'id')"
        class="info"
      >
        <small>{{ label(f) }}</small><img
          v-if="f === 'image'"
          :src="item.image"
          width="170"
        />
        <div v-else-if="f === 'extra'">
          <img v-for="src in item.extra" :src="src" width="120" />
        </div>
        <span v-else>{{ display(f, item) }}</span>
      </div>
      <p v-if="k === 'orders'">{{ item.source || "模拟支付" }} · 逐晚明细</p>
      <p v-for="n in item.lines">{{ n.date }}　¥{{ n.price }}</p>
      <p v-for="m in item.history">
        <small>{{ m.role }}　{{ m.created }}</small
        ><br />{{ m.text }}
      </p>
      <div v-if="k === 'chats' && item.state === '进行中'" class="row">
        <el-input
          v-model="reply"
          @keyup.enter="send"
          maxlength="500"
        /><el-button type="primary" @click="send">回复</el-button>
      </div></template
    ></el-drawer
  >
</template>
