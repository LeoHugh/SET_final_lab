<script lang="ts" setup>
import type {
  BuiltInCaseCode,
  BuiltInCaseDescriptor,
  GridModel,
  LoadFlowMode,
  SimulationResult,
  SimulationTask,
  SimulationTaskStatus,
} from '#/api/console/simulation';

import { computed, onMounted, onUnmounted, reactive, ref } from 'vue';

import { useAccess } from '@vben/access';
import { confirm, Page } from '@vben/common-ui';
import { formatDateTime } from '@vben/utils';

import { Alert, Button, Input, InputNumber, message, Select, Spin, Tag } from 'antdv-next';

import {
  createSimulationTask,
  deleteGridModel,
  getSimulationTaskResult,
  instantiateBuiltInCase,
  listBuiltInCases,
  listGridModels,
  listSimulationTasks,
} from '#/api/console/simulation';
import { Authority } from '#/enums';

defineOptions({ name: 'PowerGridSimulationWorkbench' });

const { hasAccessByRoles } = useAccess();
const canOperate = computed(() =>
  hasAccessByRoles([Authority.SIMULATION_ENGINEER]),
);

const loadingBuiltIn = ref(false);
const builtInCases = ref<BuiltInCaseDescriptor[]>([]);
const instantiatingCode = ref<BuiltInCaseCode | null>(null);

const loadingModels = ref(false);
const models = ref<GridModel[]>([]);
const modelTotal = ref(0);
const modelPage = ref(0);
const includeDeleted = ref(false);
const selectedModelId = ref<string>('');

const submittingTask = ref(false);
const form = reactive<{
  branchLoadingLimitPercent: number;
  loadScale: number;
  maxIterations: number;
  mode: LoadFlowMode;
  name: string;
  tolerance: number;
  voltageMaxPu: number;
  voltageMinPu: number;
}>({
  branchLoadingLimitPercent: 100,
  loadScale: 1,
  maxIterations: 30,
  mode: 'AC',
  name: 'IEEE 14 AC 基态潮流',
  tolerance: 1e-6,
  voltageMaxPu: 1.05,
  voltageMinPu: 0.95,
});

const loadingTasks = ref(false);
const tasks = ref<SimulationTask[]>([]);
const taskTotal = ref(0);
const taskPage = ref(0);
const statusFilter = ref<SimulationTaskStatus | ''>('');
const selectedTask = ref<SimulationTask | null>(null);

const loadingResult = ref(false);
const selectedResult = ref<SimulationResult | null>(null);
const resultError = ref<string>('');

let pollTimer: ReturnType<typeof setInterval> | null = null;
let polling = false;

const selectedModel = computed(
  () => models.value.find((m) => m.id === selectedModelId.value) ?? null,
);

function fmtNum(v: null | number | undefined, digits = 4): string {
  if (v === null || v === undefined || Number.isNaN(v)) return '—';
  return Number(v).toFixed(digits);
}

function fmtTime(v: null | string | undefined): string {
  if (!v) return '—';
  return formatDateTime(v) || v;
}

function statusColor(status: SimulationTaskStatus): string {
  switch (status) {
    case 'FAILED': {
      return 'red';
    }
    case 'PENDING': {
      return 'orange';
    }
    case 'RUNNING': {
      return 'blue';
    }
    case 'SUCCEEDED': {
      return 'green';
    }
    case 'TIMEOUT': {
      return 'magenta';
    }
    default: {
      return 'default';
    }
  }
}

async function loadBuiltIn() {
  loadingBuiltIn.value = true;
  try {
    const res = await listBuiltInCases();
    builtInCases.value = Array.isArray(res) ? res : [];
  } catch (error) {
    message.error(
      error instanceof Error ? error.message : '加载内置算例失败',
    );
  } finally {
    loadingBuiltIn.value = false;
  }
}

async function loadModels() {
  loadingModels.value = true;
  try {
    const res = await listGridModels({
      includeDeleted: includeDeleted.value,
      page: modelPage.value,
      size: 20,
    });
    models.value = res?.items ?? [];
    modelTotal.value = res?.total ?? 0;
    if (
      selectedModelId.value &&
      !models.value.some((m) => m.id === selectedModelId.value && !m.deleted)
    ) {
      selectedModelId.value = '';
    }
  } catch (error) {
    message.error(
      error instanceof Error ? error.message : '加载模型快照失败',
    );
  } finally {
    loadingModels.value = false;
  }
}

async function handleInstantiate(caseCode: BuiltInCaseCode) {
  instantiatingCode.value = caseCode;
  try {
    const created = await instantiateBuiltInCase(caseCode);
    message.success(`已实例化模型快照：${created.name}`);
    modelPage.value = 0;
    await loadModels();
    selectedModelId.value = created.id;
    form.name = `${caseCode} ${form.mode} 稳态潮流`;
  } catch (error) {
    message.error(error instanceof Error ? error.message : '实例化失败');
  } finally {
    instantiatingCode.value = null;
  }
}

async function handleDeleteModel(model: GridModel) {
  try {
    await confirm({
      content: `确认软删除模型快照「${model.name}」？历史任务仍可通过 modelSha256 追溯。`,
      title: '确认软删除',
    });
  } catch {
    return;
  }
  try {
    await deleteGridModel(model.id);
    message.success('模型已软删除');
    if (selectedModelId.value === model.id) {
      selectedModelId.value = '';
    }
    await loadModels();
  } catch (error) {
    message.error(error instanceof Error ? error.message : '删除模型失败');
  }
}

function validateForm(): null | string {
  if (!selectedModelId.value) return '请先在模型快照列表中选择一个有效模型';
  const trimmedName = form.name.trim();
  if (!trimmedName || trimmedName.length > 128) {
    return '任务名称必填且长度需在 1 ~ 128 字符内';
  }
  if (form.tolerance < 1e-9 || form.tolerance > 1e-2) {
    return '收敛容差 tolerance 需在 [1e-9, 1e-2] 范围内';
  }
  if (
    !Number.isInteger(form.maxIterations) ||
    form.maxIterations < 1 ||
    form.maxIterations > 1000
  ) {
    return '最大迭代次数 maxIterations 需为 [1, 1000] 整数';
  }
  if (form.loadScale < 0.1 || form.loadScale > 5) {
    return '负荷缩放系数 loadScale 需在 [0.1, 5.0] 范围内';
  }
  if (
    form.branchLoadingLimitPercent < 50 ||
    form.branchLoadingLimitPercent > 200
  ) {
    return '支路负载率上限需在 [50, 200]% 范围内';
  }
  if (
    form.voltageMinPu <= 0 ||
    form.voltageMinPu >= 2 ||
    form.voltageMaxPu <= 0 ||
    form.voltageMaxPu >= 2 ||
    form.voltageMinPu >= form.voltageMaxPu
  ) {
    return '电压上下限需满足 0 < minPu < maxPu < 2.0';
  }
  return null;
}

async function handleSubmitTask() {
  const err = validateForm();
  if (err) {
    message.warning(err);
    return;
  }
  submittingTask.value = true;
  try {
    const created = await createSimulationTask({
      modelId: selectedModelId.value,
      name: form.name.trim(),
      parameters: {
        branchLoadingLimitPercent: form.branchLoadingLimitPercent,
        loadScale: form.loadScale,
        maxIterations: form.maxIterations,
        mode: form.mode,
        tolerance: form.tolerance,
        voltageLimits: {
          maxPu: form.voltageMaxPu,
          minPu: form.voltageMinPu,
        },
      },
      taskType: 'LOAD_FLOW',
    });
    message.success(`任务已受理（${created.status}）`);
    taskPage.value = 0;
    await loadTasks();
    await selectTask(created);
  } catch (error) {
    message.error(error instanceof Error ? error.message : '提交任务失败');
  } finally {
    submittingTask.value = false;
  }
}

async function loadTasks() {
  loadingTasks.value = true;
  try {
    const res = await listSimulationTasks({
      page: taskPage.value,
      size: 20,
      status: statusFilter.value || undefined,
    });
    tasks.value = res?.items ?? [];
    taskTotal.value = res?.total ?? 0;
    if (selectedTask.value) {
      const updated = tasks.value.find((t) => t.id === selectedTask.value?.id);
      if (updated) {
        const prevStatus = selectedTask.value.status;
        selectedTask.value = updated;
        if (updated.status === 'SUCCEEDED' && prevStatus !== 'SUCCEEDED') {
          await loadTaskResult(updated.id);
        }
      }
    }
  } catch (error) {
    message.error(
      error instanceof Error ? error.message : '加载仿真任务失败',
    );
  } finally {
    loadingTasks.value = false;
  }
}

async function loadTaskResult(taskId: string) {
  loadingResult.value = true;
  resultError.value = '';
  try {
    selectedResult.value = await getSimulationTaskResult(taskId);
  } catch (error) {
    selectedResult.value = null;
    resultError.value =
      error instanceof Error ? error.message : '加载仿真结果失败';
  } finally {
    loadingResult.value = false;
  }
}

async function selectTask(task: SimulationTask) {
  selectedTask.value = task;
  selectedResult.value = null;
  resultError.value = '';
  if (task.status === 'SUCCEEDED') {
    await loadTaskResult(task.id);
  }
}

async function pollIfNeeded() {
  if (polling) return;
  const hasActive =
    tasks.value.some(
      (t) => t.status === 'PENDING' || t.status === 'RUNNING',
    ) ||
    selectedTask.value?.status === 'PENDING' ||
    selectedTask.value?.status === 'RUNNING';
  if (!hasActive) return;
  polling = true;
  try {
    await loadTasks();
  } finally {
    polling = false;
  }
}

onMounted(async () => {
  await Promise.all([loadBuiltIn(), loadModels(), loadTasks()]);
  pollTimer = setInterval(() => {
    void pollIfNeeded();
  }, 5000);
});

onUnmounted(() => {
  if (pollTimer) {
    clearInterval(pollTimer);
    pollTimer = null;
  }
});
</script>

<template>
  <Page
    description="基于 PowSyBl / OpenLoadFlow 的稳态 AC/DC 潮流仿真工作台（Sprint 1 / 4.4.2）"
    title="电网仿真"
  >
    <div class="flex flex-col gap-4">
      <!-- 区块 1: 内置 IEEE 标准算例 -->
      <section class="rounded-lg border border-border bg-card p-4">
        <div class="mb-3 flex items-center justify-between">
          <h3 class="text-base font-semibold text-foreground">
            1. 内置 IEEE 标准算例
          </h3>
          <Button size="small" @click="loadBuiltIn">刷新</Button>
        </div>
        <Spin :spinning="loadingBuiltIn">
          <div class="overflow-x-auto">
            <table class="w-full border-collapse text-left text-sm">
              <thead>
                <tr class="border-b border-border text-muted-foreground">
                  <th class="px-3 py-2">算例编码</th>
                  <th class="px-3 py-2">名称</th>
                  <th class="px-3 py-2">母线 / 支路 / 发电机</th>
                  <th class="px-3 py-2">格式</th>
                  <th class="px-3 py-2">SHA-256</th>
                  <th v-if="canOperate" class="px-3 py-2">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="item in builtInCases"
                  :key="item.caseCode"
                  class="border-b border-border/60"
                >
                  <td class="px-3 py-2 font-mono font-medium">
                    {{ item.caseCode }}
                  </td>
                  <td class="px-3 py-2">{{ item.name }}</td>
                  <td class="px-3 py-2">
                    {{ item.busCount }} / {{ item.branchCount }} /
                    {{ item.generatorCount }}
                  </td>
                  <td class="px-3 py-2">{{ item.format }}</td>
                  <td class="px-3 py-2 font-mono text-xs">
                    {{ item.sha256.slice(0, 12) }}…
                  </td>
                  <td v-if="canOperate" class="px-3 py-2">
                    <Button
                      :loading="instantiatingCode === item.caseCode"
                      size="small"
                      type="primary"
                      @click="handleInstantiate(item.caseCode)"
                    >
                      实例化为模型快照
                    </Button>
                  </td>
                </tr>
                <tr v-if="!builtInCases.length">
                  <td
                    :colspan="canOperate ? 6 : 5"
                    class="px-3 py-4 text-center text-muted-foreground"
                  >
                    暂无内置算例数据
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </Spin>
      </section>

      <!-- 区块 2: 本租户模型快照 -->
      <section class="rounded-lg border border-border bg-card p-4">
        <div class="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h3 class="text-base font-semibold text-foreground">
            2. 本租户仿真模型快照（共 {{ modelTotal }} 条）
          </h3>
          <div class="flex items-center gap-2">
            <label class="flex cursor-pointer items-center gap-1 text-xs">
              <input
                v-model="includeDeleted"
                type="checkbox"
                @change="
                  modelPage = 0;
                  loadModels();
                "
              />
              显示已软删除
            </label>
            <Button size="small" @click="loadModels">刷新</Button>
          </div>
        </div>
        <Spin :spinning="loadingModels">
          <div class="overflow-x-auto">
            <table class="w-full border-collapse text-left text-sm">
              <thead>
                <tr class="border-b border-border text-muted-foreground">
                  <th class="px-3 py-2">名称</th>
                  <th class="px-3 py-2">来源</th>
                  <th class="px-3 py-2">母线 / 支路 / 发电机</th>
                  <th class="px-3 py-2">状态</th>
                  <th class="px-3 py-2">创建时间</th>
                  <th v-if="canOperate" class="px-3 py-2">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="m in models"
                  :key="m.id"
                  :class="[
                    'border-b border-border/60',
                    m.id === selectedModelId ? 'bg-primary/10' : '',
                  ]"
                >
                  <td class="px-3 py-2 font-medium">{{ m.name }}</td>
                  <td class="px-3 py-2">
                    {{ m.sourceType }} ({{ m.builtInCase ?? m.format }})
                  </td>
                  <td class="px-3 py-2">
                    {{ m.busCount }} / {{ m.branchCount }} /
                    {{ m.generatorCount }}
                  </td>
                  <td class="px-3 py-2">
                    <Tag :color="m.deleted ? 'default' : 'green'">
                      {{ m.deleted ? '已软删除' : '可用' }}
                    </Tag>
                  </td>
                  <td class="px-3 py-2 text-xs">{{ fmtTime(m.createdAt) }}</td>
                  <td v-if="canOperate" class="flex gap-2 px-3 py-2">
                    <Button
                      :disabled="m.deleted"
                      :type="m.id === selectedModelId ? 'primary' : 'default'"
                      size="small"
                      @click="selectedModelId = m.id"
                    >
                      {{ m.id === selectedModelId ? '已选中' : '选中' }}
                    </Button>
                    <Button
                      :disabled="m.deleted"
                      danger
                      size="small"
                      @click="handleDeleteModel(m)"
                    >
                      软删除
                    </Button>
                  </td>
                </tr>
                <tr v-if="!models.length">
                  <td
                    :colspan="canOperate ? 6 : 5"
                    class="px-3 py-4 text-center text-muted-foreground"
                  >
                    暂无本租户模型快照，请先从内置算例实例化
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <div class="mt-2 flex items-center justify-end gap-2 text-xs">
            <Button
              :disabled="modelPage <= 0"
              size="small"
              @click="
                modelPage--;
                loadModels();
              "
            >
              上一页
            </Button>
            <span>第 {{ modelPage + 1 }} 页</span>
            <Button
              :disabled="(modelPage + 1) * 20 >= modelTotal"
              size="small"
              @click="
                modelPage++;
                loadModels();
              "
            >
              下一页
            </Button>
          </div>
        </Spin>
      </section>

      <!-- 区块 3: 稳态潮流任务提交（仅 SIMULATION_ENGINEER 可见） -->
      <section
        v-if="canOperate"
        class="rounded-lg border border-border bg-card p-4"
      >
        <h3 class="mb-3 text-base font-semibold text-foreground">
          3. 提交稳态潮流仿真任务（LOAD_FLOW）
        </h3>
        <div class="mb-3 text-xs text-muted-foreground">
          当前选中模型：
          <span class="font-medium text-foreground">
            {{
              selectedModel
                ? `${selectedModel.name} (${selectedModel.id})`
                : '未选择（请在上方模型快照表中点击「选中」）'
            }}
          </span>
        </div>
        <div class="grid grid-cols-1 gap-3 md:grid-cols-4">
          <div>
            <div class="mb-1 text-xs text-muted-foreground">任务名称</div>
            <Input v-model:value="form.name" :maxlength="128" />
          </div>
          <div>
            <div class="mb-1 text-xs text-muted-foreground">潮流模式</div>
            <Select
              v-model:value="form.mode"
              :options="[
                { label: 'AC（Newton-Raphson）', value: 'AC' },
                { label: 'DC（直流近似）', value: 'DC' },
              ]"
              class="w-full"
            />
          </div>
          <div>
            <div class="mb-1 text-xs text-muted-foreground">
              收敛容差 tolerance [1e-9, 1e-2]
            </div>
            <InputNumber
              v-model:value="form.tolerance"
              :max="1e-2"
              :min="1e-9"
              :step="1e-6"
              class="w-full"
            />
          </div>
          <div>
            <div class="mb-1 text-xs text-muted-foreground">
              最大迭代次数 [1, 1000]
            </div>
            <InputNumber
              v-model:value="form.maxIterations"
              :max="1000"
              :min="1"
              :precision="0"
              class="w-full"
            />
          </div>
          <div>
            <div class="mb-1 text-xs text-muted-foreground">
              负荷缩放 loadScale [0.1, 5.0]
            </div>
            <InputNumber
              v-model:value="form.loadScale"
              :max="5"
              :min="0.1"
              :step="0.1"
              class="w-full"
            />
          </div>
          <div>
            <div class="mb-1 text-xs text-muted-foreground">
              支路负载率上限 [50, 200]%
            </div>
            <InputNumber
              v-model:value="form.branchLoadingLimitPercent"
              :max="200"
              :min="50"
              :step="5"
              class="w-full"
            />
          </div>
          <div>
            <div class="mb-1 text-xs text-muted-foreground">
              电压下限 minPu (0, 2.0)
            </div>
            <InputNumber
              v-model:value="form.voltageMinPu"
              :max="1.99"
              :min="0.01"
              :step="0.01"
              class="w-full"
            />
          </div>
          <div>
            <div class="mb-1 text-xs text-muted-foreground">
              电压上限 maxPu (0, 2.0)
            </div>
            <InputNumber
              v-model:value="form.voltageMaxPu"
              :max="1.99"
              :min="0.01"
              :step="0.01"
              class="w-full"
            />
          </div>
        </div>
        <div class="mt-4">
          <Button
            :disabled="!selectedModelId"
            :loading="submittingTask"
            type="primary"
            @click="handleSubmitTask"
          >
            提交 AC/DC 潮流任务
          </Button>
        </div>
      </section>

      <!-- 区块 4: 任务列表与结果详情 -->
      <section class="rounded-lg border border-border bg-card p-4">
        <div class="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h3 class="text-base font-semibold text-foreground">
            4. 仿真任务与结果（共 {{ taskTotal }} 条）
          </h3>
          <div class="flex items-center gap-2">
            <Select
              v-model:value="statusFilter"
              :options="[
                { label: '全部状态', value: '' },
                { label: 'PENDING', value: 'PENDING' },
                { label: 'RUNNING', value: 'RUNNING' },
                { label: 'SUCCEEDED', value: 'SUCCEEDED' },
                { label: 'FAILED', value: 'FAILED' },
              ]"
              class="w-36"
              size="small"
              @change="
                taskPage = 0;
                loadTasks();
              "
            />
            <Button size="small" @click="loadTasks">刷新</Button>
          </div>
        </div>

        <Spin :spinning="loadingTasks">
          <div class="overflow-x-auto">
            <table class="w-full border-collapse text-left text-sm">
              <thead>
                <tr class="border-b border-border text-muted-foreground">
                  <th class="px-3 py-2">任务名称</th>
                  <th class="px-3 py-2">状态</th>
                  <th class="px-3 py-2">进度</th>
                  <th class="px-3 py-2">耗时 (ms)</th>
                  <th class="px-3 py-2">创建时间</th>
                  <th class="px-3 py-2">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="t in tasks"
                  :key="t.id"
                  :class="[
                    'border-b border-border/60',
                    selectedTask?.id === t.id ? 'bg-primary/10' : '',
                  ]"
                >
                  <td class="px-3 py-2 font-medium">{{ t.name }}</td>
                  <td class="px-3 py-2">
                    <Tag :color="statusColor(t.status)">{{ t.status }}</Tag>
                  </td>
                  <td class="px-3 py-2">{{ t.progressPercent }}%</td>
                  <td class="px-3 py-2">{{ t.durationMs ?? '—' }}</td>
                  <td class="px-3 py-2 text-xs">{{ fmtTime(t.createdAt) }}</td>
                  <td class="px-3 py-2">
                    <Button size="small" @click="selectTask(t)">
                      查看详情
                    </Button>
                  </td>
                </tr>
                <tr v-if="!tasks.length">
                  <td
                    class="px-3 py-4 text-center text-muted-foreground"
                    colspan="6"
                  >
                    暂无仿真任务记录
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </Spin>

        <!-- 选中任务的结果/错误详情 -->
        <div
          v-if="selectedTask"
          class="mt-4 rounded-md border border-border bg-background/50 p-4"
        >
          <div class="mb-2 flex flex-wrap items-center justify-between gap-2">
            <div class="font-semibold">
              任务详情：{{ selectedTask.name }}
              <Tag :color="statusColor(selectedTask.status)" class="ml-2">
                {{ selectedTask.status }}
              </Tag>
            </div>
            <div class="font-mono text-xs text-muted-foreground">
              traceId: {{ selectedTask.traceId }}
            </div>
          </div>

          <Alert
            v-if="selectedTask.error"
            :description="`错误码: ${selectedTask.error.code} | 原因: ${selectedTask.error.reason ?? '—'} | 可重试: ${selectedTask.error.retryable ? '是' : '否'} | 信息: ${selectedTask.error.message}`"
            class="mb-3"
            show-icon
            title="仿真任务执行失败"
            type="error"
          />

          <Alert
            v-else-if="resultError"
            :description="resultError"
            class="mb-3"
            show-icon
            title="读取结果异常"
            type="warning"
          />

          <Spin :spinning="loadingResult">
            <template v-if="selectedResult">
              <div
                class="mb-3 grid grid-cols-2 gap-3 text-sm md:grid-cols-6"
              >
                <div class="rounded border border-border p-2">
                  <div class="text-xs text-muted-foreground">模式 / 收敛</div>
                  <div class="font-semibold">
                    {{ selectedResult.loadFlow.mode }} /
                    {{
                      selectedResult.loadFlow.converged ? '已收敛' : '未收敛'
                    }}
                  </div>
                </div>
                <div class="rounded border border-border p-2">
                  <div class="text-xs text-muted-foreground">迭代次数</div>
                  <div class="font-semibold">
                    {{ selectedResult.loadFlow.iterationCount }}
                  </div>
                </div>
                <div class="rounded border border-border p-2">
                  <div class="text-xs text-muted-foreground">母线 / 支路</div>
                  <div class="font-semibold">
                    {{ selectedResult.loadFlow.summary.busCount }} /
                    {{ selectedResult.loadFlow.summary.branchCount }}
                  </div>
                </div>
                <div class="rounded border border-border p-2">
                  <div class="text-xs text-muted-foreground">总发电 (MW)</div>
                  <div class="font-semibold">
                    {{
                      fmtNum(
                        selectedResult.loadFlow.summary.totalGenerationMw,
                        6,
                      )
                    }}
                  </div>
                </div>
                <div class="rounded border border-border p-2">
                  <div class="text-xs text-muted-foreground">总负荷 (MW)</div>
                  <div class="font-semibold">
                    {{ fmtNum(selectedResult.loadFlow.summary.totalLoadMw, 6) }}
                  </div>
                </div>
                <div class="rounded border border-border p-2">
                  <div class="text-xs text-muted-foreground">有功网损 (MW)</div>
                  <div class="font-semibold">
                    {{ fmtNum(selectedResult.loadFlow.summary.totalLossMw, 6) }}
                  </div>
                </div>
              </div>

              <div class="mb-3 text-xs text-muted-foreground">
                求解引擎：PowSyBl {{ selectedResult.engine.powsyblVersion }} /
                {{ selectedResult.engine.solverName }}
                {{ selectedResult.engine.solverVersion }} / JVM
                {{ selectedResult.engine.jvmVersion }}
              </div>

              <!-- 越限清单 -->
              <div class="mb-3">
                <h4 class="mb-1 text-sm font-semibold">
                  越限清单（{{ selectedResult.violations.length }} 条）
                </h4>
                <div
                  v-if="!selectedResult.violations.length"
                  class="text-xs text-muted-foreground"
                >
                  无越限项
                </div>
                <table
                  v-else
                  class="w-full border-collapse text-left text-xs"
                >
                  <thead>
                    <tr class="border-b border-border text-muted-foreground">
                      <th class="px-2 py-1">元件</th>
                      <th class="px-2 py-1">类型</th>
                      <th class="px-2 py-1">严重级别</th>
                      <th class="px-2 py-1">实测值 / 限值</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr
                      v-for="v in selectedResult.violations"
                      :key="v.violationId"
                      class="border-b border-border/50"
                    >
                      <td class="px-2 py-1 font-mono">{{ v.elementId }}</td>
                      <td class="px-2 py-1">{{ v.type }}</td>
                      <td class="px-2 py-1">{{ v.severity }}</td>
                      <td class="px-2 py-1">
                        {{ fmtNum(v.value, 4) }} / {{ fmtNum(v.limit, 4) }}
                        {{ v.unit }}
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>

              <!-- 母线与支路结果 -->
              <div class="grid grid-cols-1 gap-4 lg:grid-cols-2">
                <div class="max-h-72 overflow-auto rounded border border-border p-2">
                  <h4 class="mb-1 text-sm font-semibold">
                    母线结果（{{ selectedResult.loadFlow.buses.length }}）
                  </h4>
                  <table class="w-full border-collapse text-left text-xs">
                    <thead>
                      <tr class="border-b border-border text-muted-foreground">
                        <th class="px-2 py-1">Bus ID</th>
                        <th class="px-2 py-1">V (kV)</th>
                        <th class="px-2 py-1">V (p.u.)</th>
                        <th class="px-2 py-1">Angle (deg)</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr
                        v-for="b in selectedResult.loadFlow.buses"
                        :key="b.busId"
                        class="border-b border-border/40"
                      >
                        <td class="px-2 py-1 font-mono">{{ b.busId }}</td>
                        <td class="px-2 py-1">{{ fmtNum(b.voltageKv, 4) }}</td>
                        <td class="px-2 py-1">{{ fmtNum(b.voltagePu, 4) }}</td>
                        <td class="px-2 py-1">{{ fmtNum(b.angleDeg, 4) }}</td>
                      </tr>
                    </tbody>
                  </table>
                </div>

                <div class="max-h-72 overflow-auto rounded border border-border p-2">
                  <h4 class="mb-1 text-sm font-semibold">
                    支路结果（{{ selectedResult.loadFlow.branches.length }}）
                  </h4>
                  <table class="w-full border-collapse text-left text-xs">
                    <thead>
                      <tr class="border-b border-border text-muted-foreground">
                        <th class="px-2 py-1">Branch ID</th>
                        <th class="px-2 py-1">P1 (MW)</th>
                        <th class="px-2 py-1">P2 (MW)</th>
                        <th class="px-2 py-1">负载率 (%)</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr
                        v-for="br in selectedResult.loadFlow.branches"
                        :key="br.branchId"
                        class="border-b border-border/40"
                      >
                        <td class="px-2 py-1 font-mono">{{ br.branchId }}</td>
                        <td class="px-2 py-1">{{ fmtNum(br.pFromMw, 4) }}</td>
                        <td class="px-2 py-1">{{ fmtNum(br.pToMw, 4) }}</td>
                        <td class="px-2 py-1">
                          {{ fmtNum(br.loadingPercent, 2) }}
                        </td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </div>
            </template>
          </Spin>
        </div>
      </section>
    </div>
  </Page>
</template>
