<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import {
  allPages,
  allowed,
  auth,
  refresh,
  request,
  type DepartmentNode,
  type Permission,
  type Role,
  type System,
  type User,
} from '../auth';
import DepartmentBranch from './DepartmentBranch.vue';

interface PermissionBranchRow {
  key: string;
  permission?: Permission;
  name: string;
  code: string;
  depth: number;
}

const roots = ref<DepartmentNode[]>([]),
  nodes = ref(new Map<string, DepartmentNode>()),
  error = ref(''),
  busy = ref(false),
  selectedDeptId = ref<string | null>(null),
  users = ref<User[]>([]),
  roles = ref<Role[]>([]),
  selectedUser = ref<User | null>(null),
  assignedRoles = ref<Role[]>([]),
  roleToAssign = ref(''),
  selectedRole = ref<Role | null>(null),
  assignedPermissions = ref<Permission[]>([]),
  systems = ref<System[]>([]),
  systemPermissions = reactive<Record<string, Permission[]>>({}),
  selectedSystemId = ref('');

const selectedDept = computed(() =>
  selectedDeptId.value ? nodes.value.get(selectedDeptId.value) : undefined,
);
const isOwnDepartment = computed(
  () => selectedDeptId.value !== null && selectedDeptId.value === String(auth.me?.departmentId),
);
const assignableRoleIds = computed(() => new Set(assignedPermissions.value.map((item) => item.id)));

async function run(action: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    await action();
  } catch (cause) {
    error.value = (cause as Error).message;
  } finally {
    busy.value = false;
  }
}

async function selectDepartment(node: DepartmentNode) {
  selectedDeptId.value = node.id;
  selectedUser.value = null;
  selectedRole.value = null;
  assignedRoles.value = [];
  assignedPermissions.value = [];
  if (!isOwnDepartment.value) {
    users.value = [];
    roles.value = [];
    return;
  }
  await run(async () => {
    users.value = await allPages<User>('/api/users');
    roles.value = await allPages<Role>('/api/roles/options');
  });
}

async function selectUser(user: User) {
  selectedUser.value = user;
  roleToAssign.value = '';
  await run(async () => {
    assignedRoles.value = await request<Role[]>(`/api/users/${user.id}/roles`);
  });
}

async function changeUserRole(roleId: string, method: 'POST' | 'DELETE') {
  const user = selectedUser.value;
  if (!user || !roleId) return;
  await run(async () => {
    const path = `/api/users/${user.id}/roles`;
    if (method === 'POST') {
      await request(path, method, { roleId });
      roleToAssign.value = '';
    } else {
      await request(`${path}/${roleId}`, method);
    }
    if (user.id === auth.me?.subject) await refresh();
    assignedRoles.value = await request<Role[]>(path);
  });
}

function buildPermissionRows(items: Permission[]): PermissionBranchRow[] {
  const result: PermissionBranchRow[] = [];
  const sorted = [...items].sort((a, b) => a.code.localeCompare(b.code));
  for (const permission of sorted) {
    const segments = (permission.code || permission.name).split('.').filter(Boolean);
    segments.forEach((segment, index) => {
      result.push({
        key: `${segments.slice(0, index + 1).join('.')}`,
        permission: index === segments.length - 1 ? permission : undefined,
        name: index === segments.length - 1 ? permission.name : segment,
        code: segments.slice(0, index + 1).join('.'),
        depth: index,
      });
    });
  }
  return result;
}

async function selectRole(role: Role) {
  selectedRole.value = role;
  selectedSystemId.value = '';
  await run(async () => {
    assignedPermissions.value = await request<Permission[]>(`/api/roles/${role.id}/permissions`);
    if (!systems.value.length) systems.value = await allPages<System>('/api/systems/options');
    for (const system of systems.value) {
      systemPermissions[system.id] = await allPages<Permission>(
        `/api/permissions/options?systemId=${system.id}`,
      );
    }
    selectedSystemId.value = systems.value[0]?.id || '';
  });
}

async function togglePermission(permission: Permission) {
  const role = selectedRole.value;
  if (!role) return;
  await run(async () => {
    const path = `/api/roles/${role.id}/permissions`;
    if (assignableRoleIds.value.has(permission.id)) {
      await request(`${path}/${permission.id}`, 'DELETE');
    } else {
      await request(path, 'POST', { permissionId: permission.id });
    }
    if (auth.me?.roles.includes(role.name)) await refresh();
    assignedPermissions.value = await request<Permission[]>(path);
  });
}

function permissionRows(systemId: string) {
  return buildPermissionRows(systemPermissions[systemId] || []);
}

function grantedInSystem(systemId: string) {
  return assignedPermissions.value.filter((item) => item.systemId === systemId).length;
}

onMounted(async () => {
  try {
    const departments = await allPages<Omit<DepartmentNode, 'children'>>('/api/departments');
    const byId = new Map<string, DepartmentNode>();
    for (const department of departments) {
      byId.set(department.id, { ...department, children: [] });
    }
    for (const node of byId.values()) {
      const parent = node.parentId === null ? undefined : byId.get(node.parentId);
      (parent?.children ?? roots.value).push(node);
    }
    nodes.value = byId;
    const own = auth.me?.departmentId ? byId.get(String(auth.me.departmentId)) : undefined;
    const initial = own ?? roots.value[0];
    if (initial) await selectDepartment(initial);
  } catch (cause) {
    error.value = (cause as Error).message;
  }
});
</script>

<template>
  <h2>部门目录</h2>
  <p v-if="error" role="alert" class="error">{{ error }}</p>
  <ul class="tree">
    <DepartmentBranch
      v-for="node in roots"
      :key="node.id"
      :node="node"
      :selected-id="selectedDeptId"
      :select="selectDepartment"
    />
  </ul>
  <section
    v-if="selectedDept"
    class="department-auth-panel"
    :aria-label="`${selectedDept.name} 授权树`"
  >
    <h3>{{ selectedDept.name }} 的成员与可分配角色</h3>
    <p v-if="!isOwnDepartment" class="error" role="status">
      仅可管理本部门（{{ auth.me?.departmentId }}）的成员与可分配角色。
    </p>
    <template v-else>
      <div class="auth-tree-branches">
        <details open>
          <summary>成员（{{ users.length }}）</summary>
          <ul class="auth-node-list">
            <li v-for="user in users" :key="user.id">
              <button
                type="button"
                class="btn btn-ghost btn-sm"
                :aria-label="`查看成员 ${user.username}`"
                @click="selectUser(user)"
              >
                {{ user.username }}（{{ user.name }}）
              </button>
              <section v-if="selectedUser?.id === user.id" class="inline-auth-actions">
                <strong>{{ user.username }} 的已分配角色</strong>
                <div class="chip-list">
                  <span v-for="role in assignedRoles" :key="role.id">
                    {{ role.name }}
                    <button
                      type="button"
                      class="btn btn-danger btn-sm"
                      :disabled="busy || !allowed('ui.user.roles')"
                      :aria-label="`撤销 ${role.name}`"
                      @click="changeUserRole(role.id, 'DELETE')"
                    >
                      撤销
                    </button>
                  </span>
                  <em v-if="!assignedRoles.length">无</em>
                </div>
                <label>
                  可分配角色
                  <select v-model="roleToAssign" :disabled="busy || !allowed('ui.user.roles')">
                    <option value="">请选择</option>
                    <option v-for="role in roles" :key="role.id" :value="role.id">
                      {{ role.name }}
                    </option>
                  </select>
                </label>
                <button
                  type="button"
                  class="btn btn-primary btn-sm"
                  :disabled="busy || !roleToAssign || !allowed('ui.user.roles')"
                  @click="changeUserRole(roleToAssign, 'POST')"
                >
                  分配
                </button>
              </section>
            </li>
          </ul>
        </details>
        <details open>
          <summary>可分配角色（{{ roles.length }}）</summary>
          <ul class="auth-node-list role-branches">
            <li v-for="role in roles" :key="role.id">
              <button
                type="button"
                class="btn btn-ghost btn-sm"
                :aria-label="`进入角色 ${role.name}`"
                @click="selectRole(role)"
              >
                {{ role.name }}
              </button>
            </li>
          </ul>
        </details>
      </div>
      <section
        v-if="selectedRole"
        class="role-permission-branches"
        :aria-label="`${selectedRole.name} 的权限分支`"
      >
        <h4>{{ selectedRole.name }} 的权限分支</h4>
        <p>直接授予该角色的权限按业务系统分支展示，可逐条授予或撤销。</p>
        <details
          v-for="system in systems"
          :key="system.id"
          :open="selectedSystemId === system.id"
          class="permission-system-branch"
        >
          <summary @click.prevent="selectedSystemId = system.id">
            {{ system.name }}（已授予 {{ grantedInSystem(system.id) }} /
            {{ systemPermissions[system.id]?.length || 0 }}）
          </summary>
          <ul class="permission-tree">
            <li
              v-for="row in permissionRows(system.id)"
              :key="`${system.id}:${row.key}`"
              :style="{ paddingLeft: `${row.depth * 18}px` }"
            >
              <template v-if="row.permission">
                <span>{{ row.name }}（{{ row.code }}）</span>
                <button
                  v-if="assignableRoleIds.has(row.permission.id)"
                  type="button"
                  class="btn btn-danger btn-sm"
                  :disabled="busy || !allowed('ui.role.permissions')"
                  :aria-label="`撤销 ${row.code}`"
                  @click="togglePermission(row.permission)"
                >
                  撤销
                </button>
                <button
                  v-else
                  type="button"
                  class="btn btn-primary btn-sm"
                  :disabled="busy || !allowed('ui.role.permissions')"
                  :aria-label="`授予 ${row.code}`"
                  @click="togglePermission(row.permission)"
                >
                  授予
                </button>
              </template>
              <span v-else>{{ row.name }}</span>
            </li>
          </ul>
        </details>
      </section>
    </template>
  </section>
</template>
