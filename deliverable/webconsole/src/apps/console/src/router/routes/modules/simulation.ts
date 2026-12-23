import type { RouteRecordRaw } from 'vue-router';

import { Authority } from '#/enums';

/** 电网仿真门户:仅仿真工程师可操作,租户/系统管理员只读,CUSTOMER_USER 不可见 */
const simulationRoles = [
  Authority.SIMULATION_ENGINEER,
  Authority.TENANT_ADMIN,
  Authority.SYS_ADMIN,
];

const routes: RouteRecordRaw[] = [
  {
    name: 'Simulation',
    path: '/simulation',
    component: () => import('#/views/console/simulation/index.vue'),
    meta: {
      authority: simulationRoles,
      icon: 'lucide:zap',
      order: 2,
      title: '电网仿真',
    },
  },
];

export default routes;
