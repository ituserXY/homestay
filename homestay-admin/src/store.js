import { ref, computed } from "vue";
import { defineStore } from "pinia";
import axios from "axios";
import { ElMessage } from "element-plus";
import { now, uid } from "virtual:model";
import {
  LayoutDashboard,
  Users,
  House,
  Layers,
  ClipboardList,
  MessagesSquare,
  Images,
  ScrollText,
  BedDouble,
  CalendarDays,
  CalendarRange,
  Send,
  Headset,
  TicketPercent,
  Coins,
  Megaphone,
  Network,
  Wallet,
  RotateCcw,
  ChartColumn,
  RefreshCcw,
  Settings2,
} from "lucide-vue-next";
export const role = ref(localStorage.role ?? "admin"),
  admin = computed(() => role.value === "admin"),
  me = computed(() => (admin.value ? "苏然" : "林远"));
export const menus = computed(() => {
  const a = admin.value;
  return [
    ["dashboard", a ? "数据概览" : "经营概览", LayoutDashboard, "工作台"],
    ...(a
      ? [
          ["users", "用户管理", Users, "业务管理"],
          ["homestays", "房源审核", House],
          ["categories", "分类管理", Layers],
        ]
      : [
          ["homestays", "我的房源", House, "房源管理"],
          ["rooms", "房型管理", BedDouble],
          ["inventory", "库存日历", CalendarDays],
          ["prices", "价格日历", CalendarRange],
        ]),
    ["orders", "订单管理", ClipboardList, a ? "" : "订单与经营"],
    ...(a
      ? [["reviews", "评价管理", MessagesSquare]]
      : [["statistics", "营收统计", ChartColumn]]),
    ["payments", "支付流水", Wallet],
    ["refunds", "退款审核", RotateCcw],
    ...(a
      ? [
          ["banners", "轮播图管理", Images, "营销管理"],
          ["coupons", "优惠券管理", TicketPercent],
          ["points", "积分管理", Coins],
          ["campaigns", "营销活动", Megaphone],
          ["channels", "渠道管理", Network],
          ["sync", "同步日志", RefreshCcw],
        ]
      : []),
    ["chats", "客服工作台", Headset, "系统服务"],
    ["messages", "通知记录", Send],
    ...(a ? [["logs", "操作日志", ScrollText]] : []),
  ].map(([key, title, icon, group]) => ({
    key,
    title,
    icon,
    group,
    path: key === "dashboard" ? "/dashboard" : "/" + role.value + "/" + key,
  }));
});
const api = axios.create({ timeout: 8000 });
api.interceptors.request.use((c) => {
  if (sessionStorage.token)
    c.headers.Authorization = "Bearer " + sessionStorage.token;
  return c;
});
api.interceptors.response.use(
  (r) => r.data,
  (e) => {
    ElMessage.error(
      e.response?.status === 409
        ? "数据已变化，请重新操作"
        : "连接失败，请检查本地服务",
    );
    throw e;
  },
);
export const useDB = defineStore("data", () => {
  const db = ref(),
    busy = ref(false);
  async function load() {
    if (!busy.value) db.value = await api.get("/demo");
  }
  async function save(action) {
    if (busy.value) return;
    busy.value = true;
    db.value.logs.unshift({
      id: uid(),
      created: now(),
      name: me.value,
      action,
      role: admin.value ? "管理员" : "房东",
    });
    try {
      db.value = await api.post("/demo", db.value);
      ElMessage.success("操作成功");
    } catch {
      db.value = await api.get("/demo");
    } finally {
      busy.value = false;
    }
  }
  const houses = computed(() =>
    db.value.homestays.filter((h) => admin.value || h.owner === me.value),
  );
  const orders = computed(() =>
    db.value.orders.filter((o) => houses.value.some((h) => h.id === o.hid)),
  );
  return {
    db,
    busy,
    load,
    save,
    houses,
    orders,
    check: async () => {
      if (
        !busy.value &&
        db.value &&
        (await api.get("/demo/version")) !== db.value.version
      )
        await load();
    },
  };
});
