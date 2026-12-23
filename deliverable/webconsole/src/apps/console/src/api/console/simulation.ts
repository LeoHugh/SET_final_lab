/**
 * 电网仿真接口
 * 契约参考:docs/02-requirements/contracts/openapi-simulation.v1.json
 * 全部请求经 `/api` 前缀由 core 鉴权代理,不直连仿真服务。
 */
import { requestClient } from '#/api/request';

/** 内置算例编码(契约 §5.2) */
export type BuiltInCaseCode = 'IEEE_14' | 'IEEE_118' | 'IEEE_30';

/** 潮流模式(契约 §5.2) */
export type LoadFlowMode = 'AC' | 'DC';

/** 任务类型(契约 §5.2,Sprint 1 仅启用 LOAD_FLOW) */
export type SimulationTaskType = 'LOAD_FLOW' | 'N1_SECURITY_ANALYSIS';

/** 任务状态(契约 §5.1) */
export type SimulationTaskStatus =
  | 'CANCELLED'
  | 'FAILED'
  | 'PENDING'
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'TIMEOUT';

/** 模型来源类型(契约 §5.2) */
export type ModelSourceType = 'BUILT_IN' | 'UPLOAD';

/** 越限类型(契约 §5.2) */
export type ViolationType =
  | 'BRANCH_OVERLOAD'
  | 'BUS_OVER_VOLTAGE'
  | 'BUS_UNDER_VOLTAGE';

/** 越限严重级别(契约 §5.2) */
export type ViolationSeverity =
  | 'CRITICAL'
  | 'INDETERMINATE'
  | 'MAJOR'
  | 'MINOR'
  | 'WARNING';

/** 内置算例描述(BuiltInCaseDescriptor) */
export interface BuiltInCaseDescriptor {
  branchCount: number;
  busCount: number;
  caseCode: BuiltInCaseCode;
  format: string;
  generatorCount: number;
  name: string;
  sha256: string;
  sizeBytes: number;
}

/** 本租户仿真模型快照(GridModelResponse) */
export interface GridModel {
  branchCount: number;
  builtInCase?: BuiltInCaseCode | null;
  busCount: number;
  createdAt: string;
  deleted: boolean;
  format: string;
  generatorCount: number;
  id: string;
  name: string;
  objectKey: string;
  sha256: string;
  sizeBytes: number;
  sourceType: ModelSourceType;
  tenantId: string;
}

/** 模型分页(GridModelPageResponse) */
export interface GridModelPage {
  items: GridModel[];
  page: number;
  size: number;
  total: number;
}

/** 电压上下限(VoltageLimits,单位 p.u.) */
export interface VoltageLimits {
  maxPu?: number;
  minPu?: number;
}

/** 稳态潮流参数(LoadFlowParameters) */
export interface LoadFlowParametersInput {
  branchLoadingLimitPercent?: number;
  loadScale?: number;
  maxIterations?: number;
  mode: LoadFlowMode;
  tolerance?: number;
  voltageLimits?: VoltageLimits;
}

/** 任务提交请求(SimulationTaskCreateRequest) */
export interface SimulationTaskCreateRequest {
  modelId: string;
  name: string;
  parameters: LoadFlowParametersInput;
  taskType: SimulationTaskType;
}

/** 引擎元数据(EngineMetadata) */
export interface EngineMetadata {
  jvmVersion: string;
  powsyblVersion: string;
  solverName: string;
  solverVersion: string;
}

/** 任务错误载荷(SimulationErrorPayload) */
export interface SimulationErrorPayload {
  code: string;
  details?: Record<string, unknown>;
  message: string;
  reason?: string;
  retryable?: boolean;
}

/** 潮流结果汇总 */
export interface LoadFlowSummary {
  branchCount: number;
  busCount: number;
  totalGenerationMw: number;
  totalLoadMw: number;
  totalLossMw: number;
}

/** 任务内结果引用(TaskResultReference) */
export interface TaskResultReference {
  diagram?: null | unknown;
  resultObjectKey?: string;
  resultSha256?: string;
  summary?: LoadFlowSummary;
}

/** 任务响应(SimulationTaskResponse) */
export interface SimulationTask {
  createdAt: string;
  createdBy: string;
  durationMs?: null | number;
  engine?: EngineMetadata | null;
  error?: null | SimulationErrorPayload;
  finishedAt?: null | string;
  id: string;
  modelFormat: string;
  modelId: string;
  modelSha256: string;
  modelSourceType: ModelSourceType;
  name: string;
  parameters?: Record<string, unknown> | null;
  progressPercent: number;
  result?: null | TaskResultReference;
  startedAt?: null | string;
  status: SimulationTaskStatus;
  taskType: SimulationTaskType;
  tenantId: string;
  traceId: string;
}

/** 任务分页(SimulationTaskPageResponse) */
export interface SimulationTaskPage {
  items: SimulationTask[];
  page: number;
  size: number;
  total: number;
}

/** 母线结果(BusResult) */
export interface BusResult {
  angleDeg: null | number;
  busId: string;
  name: null | string;
  nominalKv?: null | number;
  voltageKv: null | number;
  voltagePu: null | number;
}

/** 支路结果(BranchResult) */
export interface BranchResult {
  branchId: string;
  fromBusId: string;
  loadingPercent: null | number;
  name: null | string;
  pFromMw: null | number;
  pToMw: null | number;
  qFromMvar: null | number;
  qToMvar: null | number;
  toBusId: string;
}

/** 越限(Violation) */
export interface Violation {
  contingencyId?: null | string;
  elementId: string;
  elementName?: null | string;
  limit: number;
  phase: string;
  severity: ViolationSeverity;
  type: ViolationType;
  unit: string;
  value: number;
  violationId: string;
}

/** 潮流结果(SimulationResult.loadFlow) */
export interface LoadFlowResult {
  branches: BranchResult[];
  buses: BusResult[];
  converged: boolean;
  iterationCount: number;
  mode: LoadFlowMode;
  summary: LoadFlowSummary;
}

/** 仿真结果(SimulationResult) */
export interface SimulationResult {
  diagram?: null | unknown;
  engine: EngineMetadata;
  generatedAt: string;
  loadFlow: LoadFlowResult;
  modelId: string;
  modelSha256: string;
  schemaVersion: string;
  securityAnalysis?: null | unknown;
  taskId: string;
  taskType: SimulationTaskType;
  violations: Violation[];
}

/** 模型列表查询参数 */
export interface GridModelQuery {
  includeDeleted?: boolean;
  page?: number;
  size?: number;
}

/** 任务列表查询参数 */
export interface SimulationTaskQuery {
  modelId?: string;
  page?: number;
  size?: number;
  status?: SimulationTaskStatus;
}

/** 内置 IEEE 算例列表(GET /api/simulation/models/built-in) */
export function listBuiltInCases() {
  return requestClient.get<BuiltInCaseDescriptor[]>(
    '/simulation/models/built-in',
  );
}

/** 实例化内置算例为本租户模型快照(POST /api/simulation/models/built-in/{caseCode}/instantiate) */
export function instantiateBuiltInCase(caseCode: BuiltInCaseCode) {
  return requestClient.post<GridModel>(
    `/simulation/models/built-in/${encodeURIComponent(caseCode)}/instantiate`,
  );
}

/** 本租户仿真模型分页(GET /api/simulation/models) */
export function listGridModels(query: GridModelQuery = {}) {
  return requestClient.get<GridModelPage>('/simulation/models', {
    params: query,
  });
}

/** 软删除模型快照(DELETE /api/simulation/models/{modelId}) */
export function deleteGridModel(modelId: string) {
  return requestClient.delete<void>(
    `/simulation/models/${encodeURIComponent(modelId)}`,
  );
}

/** 提交仿真任务(POST /api/simulation/tasks) */
export function createSimulationTask(payload: SimulationTaskCreateRequest) {
  return requestClient.post<SimulationTask>('/simulation/tasks', payload);
}

/** 仿真任务分页(GET /api/simulation/tasks) */
export function listSimulationTasks(query: SimulationTaskQuery = {}) {
  return requestClient.get<SimulationTaskPage>('/simulation/tasks', {
    params: query,
  });
}

/** 查询单个任务状态(GET /api/simulation/tasks/{taskId}) */
export function getSimulationTask(taskId: string) {
  return requestClient.get<SimulationTask>(
    `/simulation/tasks/${encodeURIComponent(taskId)}`,
  );
}

/** 查询任务结果(GET /api/simulation/tasks/{taskId}/result) */
export function getSimulationTaskResult(taskId: string) {
  return requestClient.get<SimulationResult>(
    `/simulation/tasks/${encodeURIComponent(taskId)}/result`,
  );
}
