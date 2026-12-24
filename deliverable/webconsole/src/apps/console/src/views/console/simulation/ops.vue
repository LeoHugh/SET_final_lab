<script setup lang="ts">
import { onMounted, ref } from 'vue';

import {
  getSimulationAudit,
  getSimulationOps,
  grantSimulationEngineer,
  revokeSimulationEngineer,
  type SimulationAuditRecord,
  type SimulationOpsResponse,
} from '#/api/console/simulation';

defineOptions({ name: 'SimulationOpsView' });

const loading = ref(false);
const errorText = ref('');
const ops = ref<null | SimulationOpsResponse>(null);
const audits = ref<SimulationAuditRecord[]>([]);
const targetUserId = ref('');
const govStatus = ref('');

function formatBytes(bytes?: null | number): string {
  if (bytes === null || bytes === undefined || !Number.isFinite(bytes)) {
    return '—';
  }
  return `${(bytes / (1024 * 1024)).toFixed(1)} MiB`;
}

async function refreshAll() {
  loading.value = true;
  errorText.value = '';
  try {
    const [opsData, auditData] = await Promise.all([
      getSimulationOps(),
      getSimulationAudit(50),
    ]);
    ops.value = opsData;
    audits.value = auditData?.items ?? [];
  } catch (error: unknown) {
    errorText.value =
      error instanceof Error ? error.message : '加载仿真运维数据失败';
  } finally {
    loading.value = false;
  }
}

async function handleGrant() {
  const uid = targetUserId.value.trim();
  if (!uid) return;
  govStatus.value = '';
  try {
    const res = await grantSimulationEngineer(uid);
    govStatus.value = `已授予 ${res.userId} 角色 ${res.authority}（traceId=${res.traceId}）`;
    await refreshAll();
  } catch (error: unknown) {
    govStatus.value =
      error instanceof Error ? error.message : '授予角色失败';
  }
}

async function handleRevoke() {
  const uid = targetUserId.value.trim();
  if (!uid) return;
  govStatus.value = '';
  try {
    const res = await revokeSimulationEngineer(uid);
    govStatus.value = `已撤销 ${res.userId} 仿真权限（现角色 ${res.authority}，traceId=${res.traceId}）`;
    await refreshAll();
  } catch (error: unknown) {
    govStatus.value =
      error instanceof Error ? error.message : '撤销角色失败';
  }
}

onMounted(() => {
  void refreshAll();
});
</script>

<template>
  <div class="p-4 space-y-4">
    <div class="flex items-center justify-between">
      <div>
        <h2 class="text-lg font-semibold">电网仿真运维监控与角色治理</h2>
        <p class="text-xs text-gray-500">
          双副本实时健康、有界队列水位、P95 求解耗时与 SIMULATION_ENGINEER 治理审计（零 XSS 纯文本渲染）
        </p>
      </div>
      <button
        type="button"
        class="px-3 py-1.5 rounded bg-blue-600 text-white text-sm"
        :disabled="loading"
        @click="refreshAll"
      >
        {{ loading ? '刷新中...' : '刷新指标' }}
      </button>
    </div>

    <div
      v-if="errorText"
      class="p-3 rounded border border-red-300 bg-red-50 text-red-700 text-sm"
    >
      {{ errorText }}
    </div>

    <div
      v-if="ops?.degraded"
      class="p-3 rounded border border-red-400 bg-red-100 text-red-800 text-sm font-medium"
    >
      仿真服务当前处于降级状态（全部副本不可用，提交将快速返回 503 SIM-503-001，主业务链路不受影响）
    </div>

    <div v-if="ops" class="grid grid-cols-2 md:grid-cols-4 gap-3">
      <div class="p-3 rounded border bg-white">
        <div class="text-xs text-gray-500">版本 / 存活副本</div>
        <div class="text-base font-semibold">
          {{ ops.serviceVersion }} · {{ ops.healthyReplicas }} / {{ ops.totalReplicas }}
        </div>
      </div>
      <div class="p-3 rounded border bg-white">
        <div class="text-xs text-gray-500">全局在飞 / 容量（限流 {{ ops.rateLimitEnabled ? 'ON' : 'OFF' }}）</div>
        <div class="text-base font-semibold">
          {{ ops.inFlight }} / {{ ops.capacity }}
        </div>
      </div>
      <div class="p-3 rounded border bg-white">
        <div class="text-xs text-gray-500">求解 P95（最近 {{ ops.p95SampleCount }} 样本）</div>
        <div class="text-base font-semibold">
          {{ ops.p95DurationMs ?? '—' }} ms
        </div>
      </div>
      <div class="p-3 rounded border bg-white">
        <div class="text-xs text-gray-500">单副本配额（线程 + 队列）</div>
        <div class="text-base font-semibold">
          {{ ops.maxConcurrentPerReplica }} + {{ ops.queueCapacityPerReplica }}
        </div>
      </div>
    </div>

    <div v-if="ops" class="rounded border bg-white overflow-x-auto">
      <table class="min-w-full text-sm text-left">
        <thead class="bg-gray-50 border-b">
          <tr>
            <th class="px-3 py-2">副本</th>
            <th class="px-3 py-2">健康 / KLU</th>
            <th class="px-3 py-2">活跃线程</th>
            <th class="px-3 py-2">队列深度</th>
            <th class="px-3 py-2">P95 (ms)</th>
            <th class="px-3 py-2">JVM 堆内存</th>
            <th class="px-3 py-2">采样时间</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="r in ops.replicas" :key="r.replicaId" class="border-b">
            <td class="px-3 py-2 font-mono">{{ r.replicaId }}</td>
            <td class="px-3 py-2">
              <span :class="r.status === 'UP' ? 'text-green-600 font-semibold' : 'text-red-600 font-semibold'">
                {{ r.status }} / {{ r.kluStatus }}{{ r.stale ? ' (stale)' : '' }}
              </span>
            </td>
            <td class="px-3 py-2">{{ r.activeThreads ?? '—' }}</td>
            <td class="px-3 py-2">{{ r.queuedTasks ?? '—' }}</td>
            <td class="px-3 py-2">{{ r.p95DurationMs ?? '—' }}</td>
            <td class="px-3 py-2">{{ formatBytes(r.heapUsedBytes) }} / {{ formatBytes(r.heapMaxBytes) }}</td>
            <td class="px-3 py-2 font-mono text-xs">{{ r.sampledAt }}</td>
          </tr>
        </tbody>
      </table>
    </div>

    <div class="p-3 rounded border bg-white space-y-2">
      <div class="text-sm font-semibold">SIMULATION_ENGINEER 角色治理</div>
      <div class="flex flex-wrap items-center gap-2">
        <input
          v-model="targetUserId"
          type="text"
          placeholder="输入目标用户 UUID"
          class="px-2 py-1 border rounded text-sm w-80 font-mono"
        />
        <button
          type="button"
          class="px-3 py-1 rounded bg-green-600 text-white text-sm"
          @click="handleGrant"
        >
          授予仿真工程师
        </button>
        <button
          type="button"
          class="px-3 py-1 rounded bg-amber-600 text-white text-sm"
          @click="handleRevoke"
        >
          立即撤销权限
        </button>
      </div>
      <div v-if="govStatus" class="text-xs text-gray-700">{{ govStatus }}</div>
    </div>

    <div class="rounded border bg-white overflow-x-auto">
      <div class="px-3 py-2 text-sm font-semibold border-b bg-gray-50">
        运维与安全审计记录（最近 {{ audits.length }} 条）
      </div>
      <table class="min-w-full text-xs text-left">
        <thead class="bg-gray-50 border-b">
          <tr>
            <th class="px-3 py-1.5">时间</th>
            <th class="px-3 py-1.5">动作</th>
            <th class="px-3 py-1.5">结果</th>
            <th class="px-3 py-1.5">错误码</th>
            <th class="px-3 py-1.5">Trace ID</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="a in audits" :key="a.id" class="border-b">
            <td class="px-3 py-1.5 font-mono">{{ a.occurredAt }}</td>
            <td class="px-3 py-1.5 font-mono">{{ a.action }}</td>
            <td class="px-3 py-1.5">{{ a.result }}</td>
            <td class="px-3 py-1.5 font-mono">{{ a.reasonCode ?? '—' }}</td>
            <td class="px-3 py-1.5 font-mono">{{ a.traceId }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </div>
</template>
