<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch } from "vue";
import { admin, role, useDB } from "./store";
import { day, status, round } from "virtual:model";
import {
  Wallet,
  ClipboardList,
  House,
  Users,
  TrendingUp,
  TrendingDown,
  ArrowRight,
  CalendarDays,
  Star,
} from "lucide-vue-next";
import * as echarts from "echarts/core";
import { PieChart, LineChart } from "echarts/charts";
import { GridComponent, TooltipComponent } from "echarts/components";
import { CanvasRenderer } from "echarts/renderers";
import { useRoute } from "vue-router";
const stats = useRoute().path.endsWith("/statistics");
echarts.use([
  PieChart,
  LineChart,
  GridComponent,
  TooltipComponent,
  CanvasRenderer,
]);
const s = useDB(),
  range = ref(7),
  period = ref(7),
  metric = ref("营收金额"),
  trend = ref(),
  ring = ref(),
  sparks = [],
  colors = ["#376aff", "#13b99a", "#9663f8", "#ff913d", "#afbbd1", "#ec6681"];
const group = computed(() =>
  Array.from({ length: 60 }, (_, i) => {
    const date = day(i - 59),
      os = s.orders.filter((o) => o.created.startsWith(date));
    return {
      date,
      os,
      values: [
        round(
          os.reduce(
            (a, o) =>
              a +
              (["已完成", "已确认", "待确认"].includes(o.state) ? o.amount : 0),
            0,
          ),
        ),
        os.length,
        new Set(os.map((o) => o.hid)).size,
        new Set(os.map((o) => o.user)).size,
      ],
    };
  }),
);
const data = computed(() => group.value.slice(-range.value));
const cards = computed(() =>
  ["订单营收", "订单总量", "预订房源", "下单用户"].map((name, i) => {
    const sum = (a) =>
      i < 2
        ? a.reduce((n, d) => n + d.values[i], 0)
        : new Set(a.flatMap((d) => d.os.map((o) => (i === 2 ? o.hid : o.user))))
            .size;
    let value = sum(data.value),
      prev = sum(group.value.slice(-range.value * 2, -range.value));
    return {
      name,
      icon: [Wallet, ClipboardList, House, Users][i],
      value: (i ? "" : "¥") + value.toLocaleString(),
      diff: prev ? round((value / prev - 1) * 100) : 0,
    };
  }),
);
const dist = computed(() =>
  [3, 2, 1, 0, 4, 5]
    .map((id, i) => ({
      name: status[id],
      value: data.value.reduce(
        (v, x) => v + x.os.filter((o) => o.state === status[id]).length,
        0,
      ),
      itemStyle: { color: colors[i] },
    }))
    .filter((x) => x.value),
);
const total = computed(() => dist.value.reduce((v, x) => v + x.value, 0));
let charts = [],
  observer;
function line(i, small = false) {
  const color = colors[i];
  return {
    type: "line",
    smooth: 0.42,
    showSymbol: false,
    symbol: "circle",
    symbolSize: 8,
    lineStyle: { width: small ? 2 : 3 },
    itemStyle: { color },
    areaStyle: {
      color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
        { offset: 0, color: color + "54" },
        { offset: 1, color: color + "02" },
      ]),
    },
    data: data.value.map((x) => x.values[i]),
  };
}
function draw() {
  if (!charts.length) return;
  const axisLabel = { color: "#8993a7", margin: 14 };
  charts[0].setOption({
    grid: { left: 54, right: 22, top: 18, bottom: 35 },
    tooltip: { trigger: "axis" },
    xAxis: {
      type: "category",
      boundaryGap: false,
      data: data.value.map((x) => x.date.slice(5).replace("-", "/")),
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel,
    },
    yAxis: {
      type: "value",
      axisLabel,
      splitLine: { lineStyle: { type: "dashed", color: "#e9edf5" } },
    },
    series: [line(metric.value === "营收金额" ? 0 : 1)],
  });
  charts[1].setOption({
    tooltip: { trigger: "item" },
    series: [
      {
        type: "pie",
        radius: ["70%", "94%"],
        label: { show: false },
        itemStyle: { borderColor: "#fff", borderWidth: 3, borderRadius: 5 },
        data: dist.value,
      },
    ],
  });
  cards.value.forEach((c, i) =>
    charts[i + 2].setOption({
      grid: { left: 1, right: 1, top: 4, bottom: 0 },
      xAxis: { type: "category", show: false, boundaryGap: false },
      yAxis: { type: "value", show: false, scale: true },
      series: [line(i, true)],
    }),
  );
}
onMounted(() => {
  observer = new ResizeObserver(() => charts.forEach((c) => c.resize()));
  charts = [trend.value, ring.value, ...sparks].map((el) => {
    observer.observe(el);
    return echarts.init(el);
  });
  draw();
});
watch([data, metric], draw);
onBeforeUnmount(() => {
  observer.disconnect();
  charts.forEach((c) => c.dispose());
  charts = [];
});
</script>
<template>
  <div class="heading">
    <h1>{{ admin ? "数据概览" : stats ? "营收统计" : "经营概览" }}</h1>
    <i /><el-select v-model="range" style="width: 132px"
      ><template #prefix><CalendarDays :size="16" /></template
      ><el-option
        v-for="n in [7, 14, 30]"
        :value="n"
        :label="'近 ' + n + ' 天'"
    /></el-select>
  </div>
  <div class="cards">
    <div v-for="(c, i) in cards" class="panel card">
      <div class="row">
        <div
          class="square"
          :style="{ background: colors[i] + '16', color: colors[i] }"
        >
          <component :is="c.icon" :size="21" />
        </div>
        {{ c.name }}
      </div>
      <div class="number">{{ c.value }}</div>
      <small
        >较上期
        <strong :style="{ color: c.diff < 0 ? '#ef6370' : '#0db08d' }"
          ><component :is="c.diff < 0 ? TrendingDown : TrendingUp" :size="14" />
          {{ Math.abs(c.diff) }}%</strong
        ></small
      >
      <div class="spark" :ref="(e) => (sparks[i] = e)"></div>
    </div>
  </div>
  <div class="graphs">
    <div class="panel">
      <div class="row">
        <h2>经营趋势</h2>
        <i /><el-segmented
          v-model="metric"
          :options="['营收金额', '订单数量']"
        />
      </div>
      <div ref="trend" class="trend"></div>
    </div>
    <div class="panel">
      <h2>订单状态分布</h2>
      <div class="distribution">
        <div class="donut">
          <div ref="ring"></div>
          <span
            ><b>{{ total }}</b
            ><small>订单总数</small></span
          >
        </div>
        <div class="legend">
          <div v-for="d in dist" class="row">
            <em :style="{ background: d.itemStyle.color }" />{{ d.name
            }}<i /><strong>{{ d.value }}</strong
            ><small>{{ Math.round((d.value / total) * 100) }}%</small>
          </div>
        </div>
      </div>
    </div>
  </div>
  <div class="panel" v-if="stats">
    <h2>每日营收明细</h2>
    <p class="muted">
      按订单创建日汇总待确认、已确认和已完成订单金额，扣除已退款订单。
    </p>
    <el-table :data="[...data].reverse()"
      ><el-table-column prop="date" label="日期" /><el-table-column
        v-for="(c, i) in cards"
        :label="c.name"
        ><template #default="{ row }"
          >{{ i ? "" : "¥" }}{{ row.values[i] }}</template
        ></el-table-column
      ></el-table
    >
  </div>
  <div class="panel" v-else>
    <div class="row">
      <h2>最新订单</h2>
      <i /><router-link class="row link" :to="'/' + role + '/orders'"
        >查看全部 <ArrowRight :size="15"
      /></router-link>
    </div>
    <el-table :data="s.orders.slice(0, 6)"
      ><el-table-column
        prop="id"
        label="订单编号"
        width="170"
      /><el-table-column label="民宿名称" min-width="224"
        ><template #default="{ row }"
          ><div class="row">
            <img :src="s.houses.find((h) => h.id === row.hid)?.image" />{{
              s.houses.find((h) => h.id === row.hid)?.name
            }}
          </div></template
        ></el-table-column
      ><el-table-column prop="name" label="预订人" /><el-table-column
        prop="start"
        label="入住日期"
        width="128"
      /><el-table-column label="订单金额"
        ><template #default="{ row }"
          ><strong>¥{{ row.amount }}</strong></template
        ></el-table-column
      ><el-table-column label="订单状态" width="108"
        ><template #default="{ row }"
          ><span :class="'tag t' + status.indexOf(row.state)">{{
            row.state
          }}</span></template
        ></el-table-column
      ><el-table-column label="操作" width="75"
        ><template #default="{ row }"
          ><router-link class="link" :to="'/' + role + '/orders?id=' + row.id"
            >详情</router-link
          ></template
        ></el-table-column
      ></el-table
    >
  </div>
</template>
