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

/** 调整元件类型(AdjustmentElementType) */
export type AdjustmentElementType = 'GENERATOR' | 'LOAD';

/** 预想故障元件类型(ContingencyElementType) */
export type ContingencyElementType = 'BRANCH' | 'TRANSFORMER';

/** N-1 场景求解状态(ContingencyResultStatus) */
export type ContingencyResultStatus =
  | 'CONVERGED'
  | 'ISLANDED'
  | 'NON_CONVERGED'
  | 'SKIPPED';

/** 接线图类型(DiagramType) */
export type DiagramType = 'NAD' | 'SLD';

/** 潮流运行方式调整项(ElementAdjustment,契约 §8.2) */
export interface ElementAdjustment {
  elementId: string;
  elementType: AdjustmentElementType;
  targetPMw: number;
  targetQMvar?: null | number;
}

/** N-1 预想故障定义(ContingencySpec,契约 §8.3) */
export interface ContingencySpec {
  contingencyId: string;
  elementId: string;
  elementType: ContingencyElementType;
}

/** 任务结果内的接线图引用(DiagramReference) */
export interface DiagramReference {
  objectKey: string;
  sha256: string;
  type: DiagramType;
}

/** 单个预想故障求解结果(ContingencyOutcome) */
export interface ContingencyOutcome {
  contingencyId: string;
  elementId: string;
  elementType?: ContingencyElementType | string;
  iterationCount?: null | number;
  maxLoadingPercent: null | number;
  minVoltagePu: null | number;
  status: ContingencyResultStatus;
  violationCount: number;
  violationIds?: string[];
}

/** N-1 基态潮流摘要(SecurityAnalysisBaseCase) */
export interface SecurityAnalysisBaseCase {
  converged: boolean;
  iterationCount: number;
}

/** N-1 安全分析汇总(SecurityAnalysisSummary) */
export interface SecurityAnalysisSummary {
  contingencyCount: number;
  convergedCount: number;
  islandedCount: number;
  maxLoadingPercent?: null | number;
  minVoltagePu?: null | number;
  nonConvergedCount: number;
  skippedCount: number;
  violationCount: number;
}

/** N-1 安全分析结果(SecurityAnalysisResult) */
export interface SecurityAnalysisResult {
  baseCase?: null | SecurityAnalysisBaseCase;
  contingencies: ContingencyOutcome[];
  mode: LoadFlowMode;
  summary?: null | SecurityAnalysisSummary;
}

/** 稳态潮流参数(LoadFlowParameters) */
export interface LoadFlowParametersInput {
  adjustments?: ElementAdjustment[];
  branchLoadingLimitPercent?: number;
  contingencies?: ContingencySpec[];
  diagramType?: DiagramType;
  generateDiagram?: boolean;
  loadScale?: number;
  maxIterations?: number;
  mode: LoadFlowMode;
  slackBusId?: null | string;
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

/** 任务提交请求别名(页面层命名,与 SimulationTaskCreateRequest 等价) */
export type CreateSimulationTaskPayload = SimulationTaskCreateRequest;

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
  diagram?: DiagramReference | null;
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
  diagram?: DiagramReference | null;
  engine: EngineMetadata;
  generatedAt: string;
  loadFlow: LoadFlowResult;
  modelId: string;
  modelSha256: string;
  schemaVersion: string;
  securityAnalysis?: null | SecurityAnalysisResult;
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
  createdFrom?: string;
  createdTo?: string;
  modelId?: string;
  page?: number;
  size?: number;
  status?: SimulationTaskStatus;
  taskType?: SimulationTaskType;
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

/** 上传自定义电网模型(POST /api/simulation/models, multipart/form-data) */
export function uploadGridModel(file: File, name?: string) {
  const form = new FormData();
  form.append('file', file);
  if (name && name.trim()) form.append('name', name.trim());
  return requestClient.post<GridModel>('/simulation/models', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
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

/** 查询任务接线图 SVG(GET /api/simulation/tasks/{taskId}/diagram) */
export function getTaskDiagram(
  taskId: string,
  type: DiagramType = 'SLD',
): Promise<string> {
  return requestClient.get<string>(
    `/simulation/tasks/${encodeURIComponent(taskId)}/diagram`,
    {
      params: { type },
      responseType: 'text',
    },
  );
}

/** 取消仿真任务(POST /api/simulation/tasks/{taskId}/cancel) */
export function cancelSimulationTask(taskId: string) {
  return requestClient.post<SimulationTask>(
    `/simulation/tasks/${encodeURIComponent(taskId)}/cancel`,
  );
}

/** Sprint 3 PBI-13: 仿真单副本运维指标视图 */
export interface ReplicaOpsView {
  activeThreads?: null | number;
  heapMaxBytes?: null | number;
  heapUsedBytes?: null | number;
  kluStatus: string;
  p95DurationMs?: null | number;
  p95SampleCount: number;
  queuedTasks?: null | number;
  replicaId: string;
  sampledAt: string;
  stale: boolean;
  status: 'DOWN' | 'UP';
}

/** Sprint 3 PBI-13: 仿真集群运维聚合快照 */
export interface SimulationOpsResponse {
  capacity: number;
  degraded: boolean;
  healthyReplicas: number;
  inFlight: number;
  maxConcurrentPerReplica: number;
  p95DurationMs?: null | number;
  p95SampleCount: number;
  queueCapacityPerReplica: number;
  rateLimitEnabled: boolean;
  replicas: ReplicaOpsView[];
  sampledAt: string;
  serviceVersion: string;
  totalReplicas: number;
}

/** Sprint 3 PBI-13: 运维与角色治理审计记录 */
export interface SimulationAuditRecord {
  action: string;
  id: string;
  metadata?: Record<string, unknown>;
  occurredAt: string;
  operatorId: string;
  operatorTenantId?: null | string;
  reasonCode?: null | string;
  result: string;
  targetTenantId?: null | string;
  targetUserId?: null | string;
  traceId: string;
}

/** Sprint 3 PBI-13: 角色治理响应 */
export interface RoleGovernanceResponse {
  action: string;
  authority: string;
  occurredAt: string;
  role: string;
  tenantId?: null | string;
  traceId: string;
  userId: string;
}

/** 查询仿真运维聚合指标(GET /api/admin/simulation/ops) */
export function getSimulationOps() {
  return requestClient.get<SimulationOpsResponse>('/admin/simulation/ops');
}

/** 查询仿真运维与角色治理审计记录(GET /api/admin/simulation/audit) */
export function getSimulationAudit(limit = 50) {
  return requestClient.get<{ items: SimulationAuditRecord[]; total: number }>(
    '/admin/simulation/audit',
    { params: { limit } },
  );
}

/** 授予 SIMULATION_ENGINEER 角色(POST /api/admin/users/{userId}/roles/SIMULATION_ENGINEER) */
export function grantSimulationEngineer(userId: string) {
  return requestClient.post<RoleGovernanceResponse>(
    `/admin/users/${encodeURIComponent(userId)}/roles/SIMULATION_ENGINEER`,
  );
}

/** 撤销 SIMULATION_ENGINEER 角色(DELETE /api/admin/users/{userId}/roles/SIMULATION_ENGINEER) */
export function revokeSimulationEngineer(userId: string) {
  return requestClient.delete<RoleGovernanceResponse>(
    `/admin/users/${encodeURIComponent(userId)}/roles/SIMULATION_ENGINEER`,
  );
}
