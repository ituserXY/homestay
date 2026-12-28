<script setup>
import { computed, ref } from "vue";
import { useDB } from "./store";
import { night, day } from "virtual:model";
import { ElMessage, ElMessageBox } from "element-plus";
const { prices } = defineProps(["prices"]),
  s = useDB(),
  rooms = computed(() =>
    s.db.rooms.filter((r) => s.houses.some((h) => h.id === r.hid)),
  ),
  rid = ref(rooms.value[0]?.id),
  room = computed(() => rooms.value.find((x) => x.id === rid.value)),
  range = ref([day(), day()]),
  date = ref(new Date()),
  type = ref(prices ? "manual" : "stock"),
  value = ref(1),
  min = ref(1),
  stop = ref(false);
function cell(d) {
  return night(s.db, room.value, d);
}
async function apply() {
  if (
    !range.value ||
    range.value[0] < day() ||
    range.value[1] > day(365, range.value[0]) ||
    value.value == null ||
    !min.value
  )
    return ElMessage.warning("请检查参数，日期范围须在一年内且不能早于今天");
  const changes = {};
  for (let d = range.value[0]; d <= range.value[1]; d = day(1, d)) {
    const key = rid.value + "_" + d;
    if (!prices && cell(d).used > value.value)
      return ElMessage.warning(d + " 库存低于当前锁定量");
    changes[key] = {
      ...s.db.calendar[key],
      ...(prices
        ? { [type.value]: value.value, min: min.value }
        : { stock: value.value, stop: stop.value }),
    };
  }
  try {
    await ElMessageBox.confirm("确认修改所选日期？");
  } catch {
    return;
  }
  Object.assign(s.db.calendar, changes);
  s.save("更新" + (prices ? "价格" : "库存") + range.value.join(" 至 "));
}
</script>
<template>
  <div class="heading">
    <h1>{{ prices ? "价格" : "库存" }}日历</h1>
  </div>
  <div class="panel">
    <div class="row filters">
      <el-select v-model="rid" style="width: 300px"
        ><el-option
          v-for="r in rooms"
          :value="r.id"
          :label="s.houses.find((h) => h.id === r.hid).name + ' / ' + r.name"
      /></el-select>
      <el-date-picker
        v-model="range"
        type="daterange"
        value-format="YYYY-MM-DD"
        style="max-width: 300px"
      />
      <el-select v-if="prices" v-model="type" style="width: 135px"
        ><el-option
          v-for="(v, key) in {
            manual: '人工价格',
            holiday: '节假日价格',
            weekend: '周末价格',
          }"
          :label="v"
          :value="key" /></el-select
      >{{ prices ? "价格（0 清除）" : "总库存"
      }}<el-input-number v-model="value" :min="0" :max="99999" :precision="0" />
      <template v-if="prices"
        >最少入住<el-input-number
          v-model="min"
          :min="1"
          :max="30"
          :precision="0"
        />晚</template
      ><el-checkbox v-else v-model="stop">停售</el-checkbox
      ><el-button type="primary" @click="apply">批量设置</el-button>
    </div>
    <el-calendar v-if="room" v-model="date"
      ><template #date-cell="{ data }"
        ><div @click="range = [data.day, data.day]">
          {{ data.day.slice(-2) }}
          <p class="link">
            {{
              prices
                ? "¥" + cell(data.day).price
                : cell(data.day).stop
                  ? "停售"
                  : "剩余 " + cell(data.day).left
            }}
          </p>
          <small>{{
            prices
              ? "至少 " + cell(data.day).min + " 晚"
              : "已锁 " + cell(data.day).used + " / " + cell(data.day).stock
          }}</small>
        </div></template
      ></el-calendar
    >
  </div>
</template>
