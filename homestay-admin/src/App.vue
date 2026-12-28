<script setup>
import { ref, computed, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, role, admin, me, menus, useDB } from "./store";
import {
  Menu,
  ChevronRight,
  Bell,
  Maximize,
  ChevronDown,
  LogOut,
  Repeat2,
  Home,
  PanelLeft,
  RefreshCw,
} from "lucide-vue-next";
import { defineAsyncComponent } from "vue";
const Dashboard = defineAsyncComponent(() => import("./Dashboard.vue"));
const Manage = defineAsyncComponent(() => import("./Manage.vue"));
const Calendar = defineAsyncComponent(() => import("./Calendar.vue"));
import { ElMessage } from "element-plus";
const route = useRoute(),
  router = useRouter(),
  s = useDB(),
  current = computed(() => menus.value.find((x) => x.path === route.path)),
  collapsed = ref(innerWidth < 1050),
  account = ref("admin"),
  password = ref("");
function change(r) {
  sessionStorage.removeItem("token");
  role.value = "";
  s.db = null;
  account.value = r || "admin";
  password.value = "";
  router.replace("/login");
}
async function login() {
  try {
    const { token, user } = await api.post("/api/auth/login", {
      username: account.value,
      password: password.value,
    });
    if (user.role === "普通用户")
      return ElMessage.warning("请使用房东或管理员账号");
    sessionStorage.token = token;
    sessionStorage.name = me.value = user.name;
    sessionStorage.role = role.value =
      user.role === "管理员" ? "admin" : "landlord";
    await s.load();
    router.replace("/dashboard");
  } catch {}
}
const applying = ref(false),
  hostName = ref(""),
  demo = ref(false);
async function applyHost() {
  try {
    await api.post("/api/auth/register", {
      role: "LANDLORD",
      phone: account.value,
      name: hostName.value,
      password: password.value,
    });
    ElMessage.success("已提交，等待管理员启用账号");
    applying.value = false;
    password.value = "";
  } catch {}
}
function full() {
  document.fullscreenElement
    ? document.exitFullscreen()
    : document.documentElement.requestFullscreen();
}
onMounted(() => {
  api.get("/api/health").then((h) => (demo.value = h.demo));
  s.load();
  setInterval(s.check, 5000);
});
</script>
<template>
  <div v-if="route.path === '/login'" class="login">
    <form class="panel" @submit.prevent="applying ? applyHost() : login()">
      <h1>栖遇民宿</h1>
      <h2>{{ applying ? "申请入驻" : "登录管理后台" }}</h2>
      <el-input v-if="applying" v-model="hostName" placeholder="房东姓名" />
      <el-radio-group v-if="!applying" v-model="account"
        ><el-radio-button value="admin">管理员</el-radio-button
        ><el-radio-button value="landlord"
          >房东</el-radio-button
        ></el-radio-group
      ><el-input
        v-model="account"
        :placeholder="applying ? '手机号' : '账号'"
      /><el-input
        v-model="password"
        show-password
        type="password"
        placeholder="密码"
      /><el-button type="primary" native-type="submit">{{
        applying ? "提交申请" : "登录"
      }}</el-button
      ><el-button
        link
        @click="
          applying = !applying;
          account = '';
          password = '';
        "
        >{{ applying ? "返回登录" : "申请成为房东" }}</el-button
      ><small v-if="demo">演示账号 admin / landlord　密码 123456</small>
    </form>
  </div>
  <div v-else-if="current" :class="{ collapsed }" class="shell">
    <aside>
      <div class="brand">
        <svg viewBox="0 0 40 40" width="38">
          <rect width="40" height="40" rx="12" fill="#3268ff" />
          <path
            d="M8 19L20 9L32 19V30H24V21L17 27H9Z"
            stroke="white"
            stroke-width="3"
            fill="none"
            stroke-linejoin="round"
          />
          <circle cx="28" cy="11" r="2" fill="white" /></svg
        ><span>栖遇民宿</span>
      </div>
      <nav>
        <template v-for="m in menus"
          ><small v-if="m.group">{{ m.group }}</small
          ><router-link :to="m.path" :title="m.title"
            ><component :is="m.icon" :size="19" /><span>{{ m.title }}</span
            ><b
              v-if="
                m.key === 'homestays' &&
                admin &&
                s.db &&
                s.houses.some((h) => h.state === '待审核')
              "
              >{{ s.houses.filter((h) => h.state === "待审核").length }}</b
            ></router-link
          ></template
        >
      </nav>
    </aside>
    <section>
      <header>
        <PanelLeft
          class="pointer"
          @click="collapsed = !collapsed"
          :size="20"
        /><span>管理后台</span><ChevronRight :size="14" /><strong>{{
          current.title
        }}</strong
        ><i /><a class="link" href="/guest.html" target="_blank">住客端预览</a
        ><RefreshCw
          class="pointer"
          :size="18"
          @click="s.load().then(() => ElMessage.success('已刷新'))"
        /><Maximize class="pointer" :size="19" @click="full" /><el-badge
          is-dot
          :hidden="!s.db?.messages.some((m) => !m.seen)"
          ><Bell
            :size="20"
            class="pointer"
            @click="router.push('/' + role + '/messages')"
        /></el-badge>
        <el-dropdown trigger="click"
          ><div class="user">
            <img src="/assets/11.jpg" />{{ me }} ·
            {{ admin ? "管理员" : "房东" }} <ChevronDown :size="15" />
          </div>
          <template #dropdown
            ><el-dropdown-menu
              ><el-dropdown-item @click="change(admin ? 'landlord' : 'admin')"
                ><Repeat2 :size="16" />切换至{{
                  admin ? "房东" : "管理员"
                }}</el-dropdown-item
              ><el-dropdown-item @click="change('')"
                ><LogOut :size="16" />退出登录</el-dropdown-item
              ></el-dropdown-menu
            ></template
          ></el-dropdown
        >
      </header>
      <main v-if="s.db" :key="route.fullPath" v-loading="s.busy">
        <Dashboard
          v-if="['dashboard', 'statistics'].includes(current.key)"
        /><Calendar
          v-else-if="['prices', 'inventory'].includes(current.key)"
          :prices="current.key === 'prices'"
        /><Manage v-else :k="current.key" :title="current.title" />
      </main>
      <el-skeleton v-else animated />
    </section>
  </div>
</template>
