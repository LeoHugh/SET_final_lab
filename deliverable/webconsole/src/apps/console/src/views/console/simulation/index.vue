<script lang="ts" setup>
import type { EchartsUIType, ECOption } from '@vben/plugins/echarts';

import type {
  AdjustmentElementType,
  BuiltInCaseCode,
  BuiltInCaseDescriptor,
  ContingencyElementType,
  CreateSimulationTaskPayload,
  DiagramType,
  GridModel,
  LoadFlowMode,
  SimulationResult,
  SimulationTask,
  SimulationTaskStatus,
  SimulationTaskType,
} from '#/api/console/simulation';

import { computed, nextTick, onMounted, onUnmounted, reactive, ref } from 'vue';

import { useAccess } from '@vben/access';
import { confirm, Page } from '@vben/common-ui';
import { EchartsUI, useEcharts } from '@vben/plugins/echarts';
import { formatDateTime } from '@vben/utils';

import DOMPurify from 'dompurify';
import {
  Alert,
  Button,
  Input,
  InputNumber,
  message,
  Select,
  Spin,
  Switch,
  Tag,
} from 'antdv-next';

import {
  cancelSimulationTask,
  createSimulationTask,
  deleteGridModel,
  getSimulationTaskResult,
  getTaskDiagram,
  instantiateBuiltInCase,
  listBuiltInCases,
  listGridModels,
  listSimulationTasks,
  uploadGridModel,
} from '#/api/console/simulation';
import { Authority } from '#/enums';

defineOptions({ name: 'PowerGridSimulationWorkbench' });

/** 上传/接口错误统一载荷(SimulationErrorResponse) */
interface SimulationApiErrorBody {
  details?: Record<string, unknown>;
  message?: string;
  simulationErrorCode?: string;
  traceId?: string;
}

interface AdjustmentRow {
  elementId: string;
  elementType: AdjustmentElementType;
  targetPMw: number;
  targetQMvar: number;
}

interface ContingencyRow {
  contingencyId: string;
  elementId: string;
  elementType: ContingencyElementType;
}

const { hasAccessByRoles } = useAccess();
const canOperate = computed(() =>
  hasAccessByRoles([Authority.SIMULATION_ENGINEER]),
);

function extractApiError(
  error: unknown,
  fallback: string,
): { code?: string; message: string; traceId?: string } {
  const body = (error as { response?: { data?: SimulationApiErrorBody } })
    ?.response?.data;
  const code = body?.simulationErrorCode;
  const rawMessage =
    body?.message ||
    (error instanceof Error ? error.message : '') ||
    fallback;
  return {
    code,
    message: code ? `[${code}] ${rawMessage}` : rawMessage,
    traceId: body?.traceId,
  };
}

const loadingBuiltIn = ref(false);
const builtInCases = ref<BuiltInCaseDescriptor[]>([]);
const instantiatingCode = ref<BuiltInCaseCode | null>(null);

const loadingModels = ref(false);
const models = ref<GridModel[]>([]);
const modelTotal = ref(0);
const modelPage = ref(0);
const includeDeleted = ref(false);
const selectedModelId = ref<string>('');

// --- 自定义模型上传 ---
const fileInputRef = ref<HTMLInputElement | null>(null);
const uploadFile = ref<File | null>(null);
const uploadFileName = ref('');
const uploadName = ref('');
const uploadingModel = ref(false);
const uploadError = ref<{ code?: string; message: string; traceId?: string } | null>(
  null,
);
const uploadedModel = ref<GridModel | null>(null);

const submittingTask = ref(false);
const form = reactive<{
  adjustments: AdjustmentRow[];
  branchLoadingLimitPercent: number;
  contingencies: ContingencyRow[];
  diagramType: DiagramType;
  generateDiagram: boolean;
  loadScale: number;
  maxIterations: number;
  mode: LoadFlowMode;
  name: string;
  taskType: SimulationTaskType;
  tolerance: number;
  voltageMaxPu: number;
  voltageMinPu: number;
}>({
  adjustments: [],
  branchLoadingLimitPercent: 100,
  contingencies: [],
  diagramType: 'SLD',
  generateDiagram: true,
  loadScale: 1,
  maxIterations: 30,
  mode: 'AC',
  name: 'IEEE 14 AC 基态潮流',
  taskType: 'LOAD_FLOW',
  tolerance: 1e-6,
  voltageMaxPu: 1.05,
  voltageMinPu: 0.95,
});

const loadingTasks = ref(false);
const tasks = ref<SimulationTask[]>([]);
const taskTotal = ref(0);
const taskPage = ref(0);
const statusFilter = ref<SimulationTaskStatus | ''>('');
const taskTypeFilter = ref<SimulationTaskType | ''>('');
const selectedTask = ref<SimulationTask | null>(null);

const loadingResult = ref(false);
const selectedResult = ref<SimulationResult | null>(null);
const resultError = ref<string>('');

// --- SVG 接线图零 XSS 渲染 ---
const loadingDiagram = ref(false);
const diagramError = ref('');
const rawSvg = ref('');
const sanitizedSvg = ref('');
const diagramType = ref<DiagramType>('SLD');
const zoom = ref(1);
const pan = reactive({ x: 0, y: 0 });
let dragging = false;
let dragStart = { x: 0, y: 0 };
let panStart = { x: 0, y: 0 };

// --- ECharts 图表 ---
const busChartRef = ref<EchartsUIType>();
const branchChartRef = ref<EchartsUIType>();
const { renderEcharts: renderBusChart } = useEcharts(busChartRef);
const { renderEcharts: renderBranchChart } = useEcharts(branchChartRef);

const cancellingTask = ref(false);

let pollTimer: ReturnType<typeof setInterval> | null = null;
let polling = false;

const selectedModel = computed(
  () => models.value.find((m) => m.id === selectedModelId.value) ?? null,
);

const isTaskActive = computed(
  () =>
    selectedTask.value?.status === 'PENDING' ||
    selectedTask.value?.status === 'RUNNING',
);

const isTaskTerminalFailure = computed(() => {
  const status = selectedTask.value?.status;
  return status === 'FAILED' || status === 'TIMEOUT' || status === 'CANCELLED';
});

const failureTitle = computed(() => {
  switch (selectedTask.value?.status) {
    case 'CANCELLED': {
      return '仿真任务已取消';
    }
    case 'TIMEOUT': {
      return '仿真任务执行超时';
    }
    default: {
      return '仿真任务执行失败';
    }
  }
});

const failureDescription = computed(() => {
  const error = selectedTask.value?.error;
  if (error) {
    return `错误码: ${error.code} | 原因: ${error.reason ?? error.message} | 可重试: ${error.retryable ? '是' : '否'} | 信息: ${error.message}`;
  }
  switch (selectedTask.value?.status) {
    case 'CANCELLED': {
      return '任务已由用户取消，错误码: —';
    }
    case 'TIMEOUT': {
      return '任务执行超过时限，错误码: —';
    }
    case 'FAILED': {
      return '任务执行失败，后端未返回错误详情（错误码: —）';
    }
    default: {
      return '任务未处于成功状态（错误码: —）';
    }
  }
});

const canSwitchDiagram = computed(
  () =>
    selectedTask.value?.status === 'SUCCEEDED' &&
    Boolean(selectedResult.value) &&
    !loadingResult.value,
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
    case 'CANCELLED': {
      return 'default';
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

function handleFileChange(event: Event) {
  const target = event.target as HTMLInputElement | null;
  const file = target?.files?.[0] ?? null;
  uploadFile.value = file;
  uploadFileName.value = file?.name ?? '';
  uploadError.value = null;
}

async function handleUploadModel() {
  uploadError.value = null;
  uploadedModel.value = null;
  if (!uploadFile.value) {
    message.warning('请选择 .xiidm / .cdf / .m 模型文件');
    return;
  }
  uploadingModel.value = true;
  try {
    const created = await uploadGridModel(
      uploadFile.value,
      uploadName.value || undefined,
    );
    uploadedModel.value = created;
    message.success(`模型上传成功：${created.name}`);
    uploadFile.value = null;
    uploadFileName.value = '';
    uploadName.value = '';
    if (fileInputRef.value) fileInputRef.value.value = '';
    modelPage.value = 0;
    await loadModels();
    selectedModelId.value = created.id;
  } catch (error) {
    uploadError.value = extractApiError(error, '自定义模型上传失败');
    message.error(uploadError.value.message);
  } finally {
    uploadingModel.value = false;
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

function addAdjustment() {
  form.adjustments.push({
    elementId: '',
    elementType: 'LOAD',
    targetPMw: 0,
    targetQMvar: 0,
  });
}

function removeAdjustment(index: number) {
  form.adjustments.splice(index, 1);
}

function addContingency() {
  form.contingencies.push({
    contingencyId: `N1-${form.contingencies.length + 1}`,
    elementId: '',
    elementType: 'BRANCH',
  });
}

function removeContingency(index: number) {
  form.contingencies.splice(index, 1);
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
  if (form.adjustments.length > 200) {
    return '运行方式调整项最多 200 条';
  }
  for (const [index, row] of form.adjustments.entries()) {
    if (!row.elementId.trim()) {
      return `第 ${index + 1} 条调整项缺少元件 ID`;
    }
    if (
      !Number.isFinite(row.targetPMw) ||
      row.targetPMw < -10_000 ||
      row.targetPMw > 10_000
    ) {
      return `第 ${index + 1} 条调整项目标有功需在 [-10000, 10000] MW 内`;
    }
  }
  if (form.taskType === 'N1_SECURITY_ANALYSIS') {
    if (form.contingencies.length === 0) {
      return 'N-1 安全分析至少需配置 1 条预想故障';
    }
    if (form.contingencies.length > 200) {
      return '预想故障最多 200 条';
    }
    const seenIds = new Set<string>();
    for (const [index, row] of form.contingencies.entries()) {
      const contingencyId = row.contingencyId.trim();
      if (!contingencyId || contingencyId.length > 64) {
        return `第 ${index + 1} 条预想故障 contingencyId 必填且不超过 64 字符`;
      }
      if (seenIds.has(contingencyId)) {
        return `预想故障 contingencyId 重复：${contingencyId}`;
      }
      seenIds.add(contingencyId);
      if (!row.elementId.trim()) {
        return `第 ${index + 1} 条预想故障缺少元件 ID`;
      }
    }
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
    const payload: CreateSimulationTaskPayload = {
      modelId: selectedModelId.value,
      name: form.name.trim(),
      parameters: {
        adjustments: form.adjustments.map((row) => ({
          elementId: row.elementId.trim(),
          elementType: row.elementType,
          targetPMw: row.targetPMw,
          targetQMvar: row.targetQMvar,
        })),
        branchLoadingLimitPercent: form.branchLoadingLimitPercent,
        diagramType: form.diagramType,
        generateDiagram: form.generateDiagram,
        loadScale: form.loadScale,
        maxIterations: form.maxIterations,
        mode: form.mode,
        tolerance: form.tolerance,
        voltageLimits: {
          maxPu: form.voltageMaxPu,
          minPu: form.voltageMinPu,
        },
        ...(form.taskType === 'N1_SECURITY_ANALYSIS'
          ? {
              contingencies: form.contingencies.map((row) => ({
                contingencyId: row.contingencyId.trim(),
                elementId: row.elementId.trim(),
                elementType: row.elementType,
              })),
            }
          : {}),
      },
      taskType: form.taskType,
    };
    const created = await createSimulationTask(payload);
    message.success(`任务已受理（${created.status}）`);
    taskPage.value = 0;
    await loadTasks();
    await selectTask(created);
  } catch (error) {
    message.error(extractApiError(error, '提交任务失败').message);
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
      taskType: taskTypeFilter.value || undefined,
    });
    tasks.value = res?.items ?? [];
    taskTotal.value = res?.total ?? 0;
    if (selectedTask.value) {
      const updated = tasks.value.find((t) => t.id === selectedTask.value?.id);
      if (updated) {
        const prevStatus = selectedTask.value.status;
        selectedTask.value = updated;
        if (updated.status === 'SUCCEEDED' && prevStatus !== 'SUCCEEDED') {
          await loadResultAndExtras(updated.id);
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
    resultError.value = extractApiError(error, '加载仿真结果失败').message;
  } finally {
    loadingResult.value = false;
  }
}

function resetDiagramState() {
  rawSvg.value = '';
  sanitizedSvg.value = '';
  diagramError.value = '';
  resetView();
}

function resetView() {
  zoom.value = 1;
  pan.x = 0;
  pan.y = 0;
}

/**
 * SVG 消毒(AC-10-4/10-5):仅允许 SVG 标签,禁用脚本类标签与事件属性,并剔除 javascript: URI。
 */
function sanitizeSvg(svg: string): string {
  const cleaned = DOMPurify.sanitize(svg, {
    FORBID_ATTR: [
      'onload',
      'onerror',
      'onclick',
      'onmouseover',
      'onfocus',
      'onanimationstart',
    ],
    FORBID_TAGS: ['script', 'foreignObject', 'foreignobject'],
    USE_PROFILES: { svg: true },
  });
  return String(cleaned)
    .replaceAll(/j\s*a\s*v\s*a\s*s\s*c\s*r\s*i\s*p\s*t\s*:/gi, '')
    .replaceAll(/javascript%3a/gi, '');
}

async function loadDiagram(taskId: string, type: DiagramType) {
  loadingDiagram.value = true;
  diagramError.value = '';
  diagramType.value = type;
  try {
    const svg = await getTaskDiagram(taskId, type);
    rawSvg.value = typeof svg === 'string' ? svg : '';
    sanitizedSvg.value = sanitizeSvg(rawSvg.value);
    resetView();
  } catch (error) {
    rawSvg.value = '';
    sanitizedSvg.value = '';
    diagramError.value = extractApiError(error, '加载接线图失败').message;
  } finally {
    loadingDiagram.value = false;
  }
}

async function handleDiagramTypeChange(type: DiagramType) {
  if (!selectedTask.value || type === diagramType.value) return;
  if (!canSwitchDiagram.value) return;
  await loadDiagram(selectedTask.value.id, type);
}

function zoomIn() {
  zoom.value = Math.min(5, Number((zoom.value + 0.2).toFixed(2)));
}

function zoomOut() {
  zoom.value = Math.max(0.2, Number((zoom.value - 0.2).toFixed(2)));
}

function onViewerMouseDown(event: MouseEvent) {
  dragging = true;
  dragStart = { x: event.clientX, y: event.clientY };
  panStart = { x: pan.x, y: pan.y };
}

function onViewerMouseMove(event: MouseEvent) {
  if (!dragging) return;
  pan.x = panStart.x + (event.clientX - dragStart.x);
  pan.y = panStart.y + (event.clientY - dragStart.y);
}

function onViewerMouseUp() {
  dragging = false;
}

function buildBusVoltageOption(result: SimulationResult): ECOption {
  const buses = result.loadFlow.buses;
  return {
    grid: { bottom: 24, containLabel: true, left: 8, right: 16, top: 32 },
    series: [
      {
        barMaxWidth: 28,
        data: buses.map((b) => b.voltagePu ?? 0),
        itemStyle: { color: '#3b82f6' },
        name: '母线电压 (p.u.)',
        type: 'bar',
      },
    ],
    tooltip: { trigger: 'axis' },
    xAxis: {
      axisLabel: { interval: 0, rotate: 45 },
      data: buses.map((b, index) => b.name || b.busId || `BUS-${index + 1}`),
      type: 'category',
    },
    yAxis: { name: 'V (p.u.)', type: 'value' },
  };
}

function buildBranchLoadingOption(result: SimulationResult): ECOption {
  const branches = result.loadFlow.branches;
  return {
    grid: { bottom: 24, containLabel: true, left: 8, right: 16, top: 32 },
    series: [
      {
        barMaxWidth: 28,
        data: branches.map((br) => br.loadingPercent ?? 0),
        itemStyle: { color: '#f97316' },
        name: '负载率 (%)',
        type: 'bar',
      },
    ],
    tooltip: { trigger: 'axis' },
    xAxis: {
      axisLabel: { interval: 0, rotate: 45 },
      data: branches.map(
        (br, index) => br.name || br.branchId || `BRANCH-${index + 1}`,
      ),
      type: 'category',
    },
    yAxis: { name: '负载率 (%)', type: 'value' },
  };
}

async function renderResultCharts(result: SimulationResult | null) {
  if (!result) return;
  await nextTick();
  if (result.loadFlow.buses.length > 0) {
    await renderBusChart(buildBusVoltageOption(result));
  }
  if (result.loadFlow.branches.length > 0) {
    await renderBranchChart(buildBranchLoadingOption(result));
  }
}

async function loadResultAndExtras(taskId: string) {
  resetDiagramState();
  await loadTaskResult(taskId);
  await renderResultCharts(selectedResult.value);
  const diagram = selectedResult.value?.diagram;
  if (diagram) {
    await loadDiagram(taskId, diagram.type);
  }
}

async function selectTask(task: SimulationTask) {
  selectedTask.value = task;
  selectedResult.value = null;
  resultError.value = '';
  resetDiagramState();
  if (task.status === 'SUCCEEDED') {
    await loadResultAndExtras(task.id);
  }
}

async function handleCancelTask(task: SimulationTask) {
  cancellingTask.value = true;
  try {
    const cancelled = await cancelSimulationTask(task.id);
    message.success('已提交取消请求');
    if (cancelled) {
      selectedTask.value = cancelled;
    }
    await loadTasks();
    if (selectedTask.value?.id === task.id) {
      const updated = tasks.value.find((t) => t.id === task.id);
      if (updated) selectedTask.value = updated;
    }
  } catch (error) {
    message.error(extractApiError(error, '取消任务失败').message);
  } finally {
    cancellingTask.value = false;
  }
}

function downloadTextFile(content: string, filename: string, mime: string) {
  const blob = new Blob([content], { type: mime });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  anchor.click();
  URL.revokeObjectURL(url);
}

/** 本地导出结果 JSON:{taskId}.json(AC-10-7) */
function handleExportJson() {
  if (!selectedTask.value) return;
  const payload = selectedResult.value ?? selectedTask.value;
  downloadTextFile(
    JSON.stringify(payload, null, 2),
    `${selectedTask.value.id}.json`,
    'application/json;charset=utf-8',
  );
  message.success('结果 JSON 已导出');
}

/** 本地导出 SVG:{taskId}-{diagramType}.svg(AC-10-7,仅导出已消毒内容) */
function handleExportSvg() {
  if (!selectedTask.value) return;
  if (!sanitizedSvg.value) {
    message.warning('当前任务暂无可导出的 SVG 接线图');
    return;
  }
  downloadTextFile(
    sanitizedSvg.value,
    `${selectedTask.value.id}-${diagramType.value}.svg`,
    'image/svg+xml;charset=utf-8',
  );
  message.success('SVG 接线图已导出');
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
    description="基于 PowSyBl / OpenLoadFlow 的潮流与 N-1 安全分析仿真工作台（Sprint 3 / 4.4.4）"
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

      <!-- 区块 2: 本租户模型快照 + 自定义模型上传 -->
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

        <!-- 模型上传区(仅 SIMULATION_ENGINEER 可见) -->
        <div
          v-if="canOperate"
          class="mb-4 rounded-md border border-dashed border-border p-3"
        >
          <div class="mb-2 text-sm font-semibold text-foreground">
            上传自定义模型（.xiidm / .cdf / .m）
          </div>
          <div class="flex flex-wrap items-end gap-3">
            <div>
              <div class="mb-1 text-xs text-muted-foreground">选择模型文件</div>
              <input
                ref="fileInputRef"
                accept=".xiidm,.cdf,.m"
                class="text-xs"
                type="file"
                @change="handleFileChange"
              />
            </div>
            <div>
              <div class="mb-1 text-xs text-muted-foreground">模型名称（可选）</div>
              <Input
                v-model:value="uploadName"
                :maxlength="128"
                placeholder="留空则使用后端默认命名"
                class="w-64"
              />
            </div>
            <Button
              :disabled="!uploadFile"
              :loading="uploadingModel"
              type="primary"
              @click="handleUploadModel"
            >
              上传模型
            </Button>
          </div>
          <div v-if="uploadFileName" class="mt-2 text-xs text-muted-foreground">
            已选择文件：{{ uploadFileName }}
          </div>
          <Alert
            v-if="uploadError"
            :description="`错误码: ${uploadError.code ?? '—'} | 原因: ${uploadError.message}${uploadError.traceId ? ` | traceId: ${uploadError.traceId}` : ''}`"
            class="mt-3"
            show-icon
            title="模型上传失败"
            type="error"
          />
          <Alert
            v-if="uploadedModel"
            :description="`${uploadedModel.name}（${uploadedModel.id}）| 格式: ${uploadedModel.format} | 母线/支路/发电机: ${uploadedModel.busCount}/${uploadedModel.branchCount}/${uploadedModel.generatorCount} | SHA-256: ${uploadedModel.sha256.slice(0, 16)}…`"
            class="mt-3"
            show-icon
            title="模型上传成功"
            type="success"
          />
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
                    暂无本租户模型快照，请先从内置算例实例化或上传自定义模型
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

      <!-- 区块 3: 仿真任务提交（仅 SIMULATION_ENGINEER 可见） -->
      <section
        v-if="canOperate"
        class="rounded-lg border border-border bg-card p-4"
      >
        <h3 class="mb-3 text-base font-semibold text-foreground">
          3. 提交仿真任务（LOAD_FLOW / N1_SECURITY_ANALYSIS）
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
            <div class="mb-1 text-xs text-muted-foreground">任务类型</div>
            <Select
              v-model:value="form.taskType"
              :options="[
                { label: 'LOAD_FLOW（稳态潮流）', value: 'LOAD_FLOW' },
                {
                  label: 'N1_SECURITY_ANALYSIS（N-1 安全分析）',
                  value: 'N1_SECURITY_ANALYSIS',
                },
              ]"
              class="w-full"
            />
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
          <div>
            <div class="mb-1 text-xs text-muted-foreground">生成接线图</div>
            <div class="flex items-center gap-2">
              <Switch v-model:checked="form.generateDiagram" />
              <span class="text-xs text-muted-foreground">
                {{ form.generateDiagram ? '开启' : '关闭' }}
              </span>
            </div>
          </div>
          <div>
            <div class="mb-1 text-xs text-muted-foreground">接线图类型</div>
            <Select
              v-model:value="form.diagramType"
              :disabled="!form.generateDiagram"
              :options="[
                { label: 'SLD（单线图）', value: 'SLD' },
                { label: 'NAD（网络拓扑图）', value: 'NAD' },
              ]"
              class="w-full"
            />
          </div>
        </div>

        <!-- 运行方式调整项 -->
        <div class="mt-4">
          <div class="mb-2 flex items-center justify-between">
            <div class="text-sm font-semibold text-foreground">
              运行方式调整项 adjustments（{{ form.adjustments.length }} 条）
            </div>
            <Button size="small" @click="addAdjustment">新增调整项</Button>
          </div>
          <div
            v-if="!form.adjustments.length"
            class="text-xs text-muted-foreground"
          >
            暂无调整项（可选）
          </div>
          <div v-else class="flex flex-col gap-2">
            <div
              v-for="(row, index) in form.adjustments"
              :key="index"
              class="flex flex-wrap items-end gap-2"
            >
              <div>
                <div class="mb-1 text-xs text-muted-foreground">元件类型</div>
                <Select
                  v-model:value="row.elementType"
                  :options="[
                    { label: 'LOAD', value: 'LOAD' },
                    { label: 'GENERATOR', value: 'GENERATOR' },
                  ]"
                  class="w-32"
                  size="small"
                />
              </div>
              <div>
                <div class="mb-1 text-xs text-muted-foreground">元件 ID</div>
                <Input
                  v-model:value="row.elementId"
                  placeholder="如 LOAD-1"
                  size="small"
                  class="w-48"
                />
              </div>
              <div>
                <div class="mb-1 text-xs text-muted-foreground">
                  目标有功 targetPMw
                </div>
                <InputNumber
                  v-model:value="row.targetPMw"
                  :max="10000"
                  :min="-10000"
                  size="small"
                  class="w-36"
                />
              </div>
              <div>
                <div class="mb-1 text-xs text-muted-foreground">
                  目标无功 targetQMvar
                </div>
                <InputNumber
                  v-model:value="row.targetQMvar"
                  :max="10000"
                  :min="-10000"
                  size="small"
                  class="w-36"
                />
              </div>
              <Button
                danger
                size="small"
                @click="removeAdjustment(index)"
              >
                删除
              </Button>
            </div>
          </div>
        </div>

        <!-- N-1 预想故障 -->
        <div v-if="form.taskType === 'N1_SECURITY_ANALYSIS'" class="mt-4">
          <div class="mb-2 flex items-center justify-between">
            <div class="text-sm font-semibold text-foreground">
              预想故障 contingencies（{{ form.contingencies.length }} 条，至少 1 条）
            </div>
            <Button size="small" @click="addContingency">新增预想故障</Button>
          </div>
          <div
            v-if="!form.contingencies.length"
            class="text-xs text-muted-foreground"
          >
            N-1 安全分析需要至少 1 条预想故障
          </div>
          <div v-else class="flex flex-col gap-2">
            <div
              v-for="(row, index) in form.contingencies"
              :key="index"
              class="flex flex-wrap items-end gap-2"
            >
              <div>
                <div class="mb-1 text-xs text-muted-foreground">
                  contingencyId
                </div>
                <Input
                  v-model:value="row.contingencyId"
                  :maxlength="64"
                  placeholder="如 N1-1"
                  size="small"
                  class="w-36"
                />
              </div>
              <div>
                <div class="mb-1 text-xs text-muted-foreground">元件类型</div>
                <Select
                  v-model:value="row.elementType"
                  :options="[
                    { label: 'BRANCH', value: 'BRANCH' },
                    { label: 'TRANSFORMER', value: 'TRANSFORMER' },
                  ]"
                  class="w-36"
                  size="small"
                />
              </div>
              <div>
                <div class="mb-1 text-xs text-muted-foreground">元件 ID</div>
                <Input
                  v-model:value="row.elementId"
                  placeholder="如 LINE-1-2"
                  size="small"
                  class="w-48"
                />
              </div>
              <Button
                danger
                size="small"
                @click="removeContingency(index)"
              >
                删除
              </Button>
            </div>
          </div>
        </div>

        <div class="mt-4">
          <Button
            :disabled="!selectedModelId"
            :loading="submittingTask"
            type="primary"
            @click="handleSubmitTask"
          >
            {{
              form.taskType === 'N1_SECURITY_ANALYSIS'
                ? '提交 N-1 安全分析任务'
                : '提交 AC/DC 潮流任务'
            }}
          </Button>
        </div>
      </section>

      <!-- 区块 4: 任务列表与结果详情 -->
      <section class="rounded-lg border border-border bg-card p-4">
        <div class="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h3 class="text-base font-semibold text-foreground">
            4. 仿真任务与结果（共 {{ taskTotal }} 条）
          </h3>
          <div class="flex flex-wrap items-center gap-2">
            <Select
              v-model:value="statusFilter"
              :options="[
                { label: '全部状态', value: '' },
                { label: 'PENDING', value: 'PENDING' },
                { label: 'RUNNING', value: 'RUNNING' },
                { label: 'SUCCEEDED', value: 'SUCCEEDED' },
                { label: 'FAILED', value: 'FAILED' },
                { label: 'TIMEOUT', value: 'TIMEOUT' },
                { label: 'CANCELLED', value: 'CANCELLED' },
              ]"
              class="w-36"
              size="small"
              @change="
                taskPage = 0;
                loadTasks();
              "
            />
            <Select
              v-model:value="taskTypeFilter"
              :options="[
                { label: '全部任务类型', value: '' },
                { label: 'LOAD_FLOW', value: 'LOAD_FLOW' },
                { label: 'N1_SECURITY_ANALYSIS', value: 'N1_SECURITY_ANALYSIS' },
              ]"
              class="w-48"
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
                  <th class="px-3 py-2">任务类型</th>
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
                  <td class="px-3 py-2 font-mono text-xs">{{ t.taskType }}</td>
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
                    colspan="7"
                  >
                    暂无仿真任务记录
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <div class="mt-2 flex items-center justify-end gap-2 text-xs">
            <Button
              :disabled="taskPage <= 0"
              size="small"
              @click="
                taskPage--;
                loadTasks();
              "
            >
              上一页
            </Button>
            <span>第 {{ taskPage + 1 }} 页</span>
            <Button
              :disabled="(taskPage + 1) * 20 >= taskTotal"
              size="small"
              @click="
                taskPage++;
                loadTasks();
              "
            >
              下一页
            </Button>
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
              <Tag class="ml-1">{{ selectedTask.taskType }}</Tag>
            </div>
            <div class="flex flex-wrap items-center gap-2">
              <Button size="small" @click="handleExportJson">导出结果 JSON</Button>
              <Button
                :disabled="!sanitizedSvg"
                size="small"
                @click="handleExportSvg"
              >
                导出 SVG
              </Button>
              <span class="font-mono text-xs text-muted-foreground">
                traceId: {{ selectedTask.traceId }}
              </span>
            </div>
          </div>

          <!-- 进行中状态(AC-10-6) -->
          <div
            v-if="isTaskActive"
            class="mb-3 flex flex-wrap items-center justify-between gap-2 rounded border border-blue-400/40 bg-blue-500/10 p-3 text-sm"
          >
            <div class="flex items-center gap-2">
              <Spin size="small" />
              <span>
                任务计算中（{{ selectedTask.status }}，进度
                {{ selectedTask.progressPercent }}%）…
              </span>
            </div>
            <Button
              :loading="cancellingTask"
              danger
              size="small"
              @click="handleCancelTask(selectedTask)"
            >
              取消任务
            </Button>
          </div>

          <!-- 失败/超时/取消状态(AC-10-6) -->
          <Alert
            v-else-if="isTaskTerminalFailure"
            :description="failureDescription"
            class="mb-3"
            show-icon
            :title="failureTitle"
            type="error"
          />

          <Alert
            v-else-if="selectedTask.error"
            :description="`错误码: ${selectedTask.error.code} | 原因: ${selectedTask.error.reason ?? '—'} | 可重试: ${selectedTask.error.retryable ? '是' : '否'} | 信息: ${selectedTask.error.message}`"
            class="mb-3"
            show-icon
            title="仿真任务错误"
            type="error"
          />

          <Alert
            v-if="resultError"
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

              <!-- N-1 安全分析结果 -->
              <div v-if="selectedResult.securityAnalysis" class="mb-3">
                <h4 class="mb-1 text-sm font-semibold">
                  N-1 安全分析结果（{{
                    selectedResult.securityAnalysis.contingencies.length
                  }}
                  个场景）
                </h4>
                <div
                  v-if="selectedResult.securityAnalysis.summary"
                  class="mb-2 text-xs text-muted-foreground"
                >
                  场景总数
                  {{ selectedResult.securityAnalysis.summary.contingencyCount }} |
                  收敛 {{ selectedResult.securityAnalysis.summary.convergedCount }} |
                  未收敛
                  {{ selectedResult.securityAnalysis.summary.nonConvergedCount }} |
                  孤岛 {{ selectedResult.securityAnalysis.summary.islandedCount }} |
                  跳过 {{ selectedResult.securityAnalysis.summary.skippedCount }} |
                  越限
                  {{ selectedResult.securityAnalysis.summary.violationCount }}
                </div>
                <div
                  v-if="!selectedResult.securityAnalysis.contingencies.length"
                  class="text-xs text-muted-foreground"
                >
                  无预想故障结果
                </div>
                <div v-else class="overflow-x-auto">
                  <table class="w-full border-collapse text-left text-xs">
                    <thead>
                      <tr class="border-b border-border text-muted-foreground">
                        <th class="px-2 py-1">contingencyId</th>
                        <th class="px-2 py-1">elementId</th>
                        <th class="px-2 py-1">状态</th>
                        <th class="px-2 py-1">越限数</th>
                        <th class="px-2 py-1">最大负载率 (%)</th>
                        <th class="px-2 py-1">最低电压 (p.u.)</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr
                        v-for="c in selectedResult.securityAnalysis
                          .contingencies"
                        :key="c.contingencyId"
                        class="border-b border-border/50"
                      >
                        <td class="px-2 py-1 font-mono">
                          {{ c.contingencyId }}
                        </td>
                        <td class="px-2 py-1 font-mono">{{ c.elementId }}</td>
                        <td class="px-2 py-1">
                          <Tag
                            :color="
                              c.status === 'CONVERGED'
                                ? c.violationCount > 0
                                  ? 'orange'
                                  : 'green'
                                : 'red'
                            "
                          >
                            {{ c.status }}
                          </Tag>
                        </td>
                        <td class="px-2 py-1">{{ c.violationCount }}</td>
                        <td class="px-2 py-1">
                          {{ fmtNum(c.maxLoadingPercent, 2) }}
                        </td>
                        <td class="px-2 py-1">
                          {{ fmtNum(c.minVoltagePu, 4) }}
                        </td>
                      </tr>
                    </tbody>
                  </table>
                </div>
              </div>

              <!-- ECharts 图表区:母线电压分布 + 支路负载率 -->
              <div class="mb-3 grid grid-cols-1 gap-4 lg:grid-cols-2">
                <div
                  v-if="selectedResult.loadFlow.buses.length > 0"
                  class="rounded border border-border p-2"
                >
                  <h4 class="mb-1 text-sm font-semibold">
                    母线电压分布（{{
                      selectedResult.loadFlow.buses.length
                    }}
                    个数据点）
                  </h4>
                  <EchartsUI ref="busChartRef" height="280px" />
                </div>
                <div
                  v-else
                  class="rounded border border-border p-2 text-xs text-muted-foreground"
                >
                  无母线结果数据
                </div>
                <div
                  v-if="selectedResult.loadFlow.branches.length > 0"
                  class="rounded border border-border p-2"
                >
                  <h4 class="mb-1 text-sm font-semibold">
                    支路负载率（{{
                      selectedResult.loadFlow.branches.length
                    }}
                    个数据点）
                  </h4>
                  <EchartsUI ref="branchChartRef" height="280px" />
                </div>
                <div
                  v-else
                  class="rounded border border-border p-2 text-xs text-muted-foreground"
                >
                  无支路结果数据
                </div>
              </div>

              <!-- SVG 接线图零 XSS 安全渲染区(AC-10-4/10-5) -->
              <div
                v-if="selectedTask.status === 'SUCCEEDED'"
                class="mb-3 rounded border border-border p-2"
              >
                <div class="mb-2 flex flex-wrap items-center justify-between gap-2">
                  <h4 class="text-sm font-semibold">
                    SVG 接线图（{{ diagramType }}）
                  </h4>
                  <div class="flex flex-wrap items-center gap-2">
                    <Button
                      :disabled="!canSwitchDiagram || loadingDiagram"
                      :type="diagramType === 'SLD' ? 'primary' : 'default'"
                      size="small"
                      @click="handleDiagramTypeChange('SLD')"
                    >
                      SLD
                    </Button>
                    <Button
                      :disabled="!canSwitchDiagram || loadingDiagram"
                      :type="diagramType === 'NAD' ? 'primary' : 'default'"
                      size="small"
                      @click="handleDiagramTypeChange('NAD')"
                    >
                      NAD
                    </Button>
                    <Button
                      :disabled="!sanitizedSvg"
                      size="small"
                      @click="zoomOut"
                    >
                      Zoom Out
                    </Button>
                    <Button
                      :disabled="!sanitizedSvg"
                      size="small"
                      @click="zoomIn"
                    >
                      Zoom In
                    </Button>
                    <Button
                      :disabled="!sanitizedSvg"
                      size="small"
                      @click="resetView"
                    >
                      Reset
                    </Button>
                  </div>
                </div>
                <Alert
                  v-if="diagramError"
                  :description="diagramError"
                  class="mb-2"
                  show-icon
                  title="接线图加载失败"
                  type="warning"
                />
                <Spin :spinning="loadingDiagram">
                  <div
                    class="relative h-[480px] overflow-hidden rounded border border-border bg-background"
                    @mousedown="onViewerMouseDown"
                    @mousemove="onViewerMouseMove"
                    @mouseup="onViewerMouseUp"
                    @mouseleave="onViewerMouseUp"
                  >
                    <!-- eslint-disable-next-line vue/no-v-html -->
                    <div
                      v-if="sanitizedSvg"
                      class="svg-viewer absolute top-0 left-0 origin-top-left"
                      :style="{
                        transform: `translate(${pan.x}px, ${pan.y}px) scale(${zoom})`,
                      }"
                      v-html="sanitizedSvg"
                    ></div>
                    <div
                      v-else-if="!loadingDiagram && !diagramError"
                      class="flex h-full items-center justify-center text-xs text-muted-foreground"
                    >
                      {{
                        selectedResult.diagram
                          ? '暂无 SVG 接线图'
                          : '该任务未生成接线图（提交任务时需开启 generateDiagram）'
                      }}
                    </div>
                  </div>
                </Spin>
              </div>

              <!-- 母线与支路结果明细 -->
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

<style scoped>
.svg-viewer :deep(svg) {
  display: block;
  height: auto;
  max-width: none;
}
</style>
