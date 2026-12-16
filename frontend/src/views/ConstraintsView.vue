<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import {
  request,
  allPages,
  PAGE_SIZE,
  type Page,
  type Constraint,
  type Role,
  type Permission,
  type System,
  type DepartmentNode,
} from '../auth';

interface Option {
  id: string;
  label: string;
}
interface FormState {
  key: string;
  name: string;
  type: string;
  relationType: string;
  scopeType: string;
  scopeRef: string;
  measure: string;
  max: number;
  memberIds: string[];
  ifMemberId: string;
  requireMemberIds: string[];
  enabled: boolean;
  description: string;
}
const TYPE_LABELS: Record<string, string> = {
  CARDINALITY: '基数',
  MUTUAL_EXCLUSION: '互斥',
  COEXISTENCE: '共现',
};
const RELATION_LABELS: Record<string, string> = {
  USER_ROLE: '用户角色',
  ROLE_PERMISSION: '角色权限',
};
const SCOPE_LABELS: Record<string, string> = {
  GLOBAL: '全局',
  DEPARTMENT: '部门',
  SYSTEM: '系统',
};
const MEASURE_LABELS: Record<string, string> = {
  ROLES_PER_USER: '每用户角色数',
  USERS_PER_ROLE: '每角色用户数',
  PERMISSIONS_PER_ROLE: '每角色权限数',
  ROLES_PER_PERMISSION: '每权限角色数',
};
const blank = (): FormState => ({
  key: '',
  name: '',
  type: 'CARDINALITY',
  relationType: 'USER_ROLE',
  scopeType: 'GLOBAL',
  scopeRef: '',
  measure: 'ROLES_PER_USER',
  max: 1,
  memberIds: [],
  ifMemberId: '',
  requireMemberIds: [],
  enabled: true,
  description: '',
});
const constraints = ref<Constraint[]>([]),
  page = ref(0),
  total = ref(0),
  form = ref<FormState>(blank()),
  editing = ref<Constraint | null>(null),
  roleMembers = ref<Option[]>([]),
  permissionMembers = ref<Option[]>([]),
  departments = ref<Option[]>([]),
  systems = ref<System[]>([]),
  error = ref(''),
  optionsError = ref(''),
  busy = ref(false);
const members = computed(() =>
  form.value.relationType === 'USER_ROLE' ? roleMembers.value : permissionMembers.value,
);
const measures = computed(() =>
  form.value.relationType === 'USER_ROLE'
    ? ['ROLES_PER_USER', 'USERS_PER_ROLE']
    : ['PERMISSIONS_PER_ROLE', 'ROLES_PER_PERMISSION'],
);
const scopeRefs = computed<Option[]>(() =>
  form.value.scopeType === 'SYSTEM'
    ? systems.value.map((system) => ({
        id: system.id,
        label: `${system.name}（${system.systemKey}）`,
      }))
    : departments.value.map((department) => ({
        id: department.id,
        label: department.label,
      })),
);
function labelOf(options: Option[], id: string) {
  return options.find((option) => option.id === id)?.label ?? id;
}
async function run(action: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    await action();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function load() {
  const data = await request<Page<Constraint>>(
    `/api/constraints?page=${page.value}&size=${PAGE_SIZE}`,
  );
  constraints.value = data.items;
  total.value = data.total;
}
async function loadOptions() {
  optionsError.value = '';
  try {
    departments.value = (await allPages<DepartmentNode>('/api/departments')).map((department) => ({
      id: department.id,
      label: department.name,
    }));
  } catch {
    optionsError.value = '部门候选无法加载，部门作用域需要目录权限。';
  }
  try {
    systems.value = await allPages<System>('/api/systems/options');
  } catch {
    optionsError.value = '业务系统候选无法加载，系统作用域和权限成员需要目录权限。';
  }
  try {
    roleMembers.value = (await allPages<Role>('/api/roles/options')).map((role) => ({
      id: role.id,
      label: role.name,
    }));
  } catch {
    optionsError.value = '角色候选无法加载，用户角色约束的成员下拉不可用。';
  }
  try {
    const all: Option[] = [];
    for (const system of systems.value) {
      const permissions = await allPages<Permission>(
        `/api/permissions/options?systemId=${system.id}`,
      );
      all.push(
        ...permissions.map((permission) => ({
          id: permission.id,
          label: `${system.name} / ${permission.name}（${permission.code}）`,
        })),
      );
    }
    permissionMembers.value = all;
  } catch {
    optionsError.value = '权限候选无法加载，角色权限约束的成员下拉不可用。';
  }
}
function resetMemberSelection() {
  form.value.memberIds = [];
  form.value.ifMemberId = '';
  form.value.requireMemberIds = [];
}
function changeRelation() {
  if (!measures.value.includes(form.value.measure)) form.value.measure = measures.value[0];
  resetMemberSelection();
}
function changeType() {
  resetMemberSelection();
}
function parameters(): Record<string, unknown> {
  if (form.value.type === 'CARDINALITY')
    return { measure: form.value.measure, max: Number(form.value.max) };
  if (form.value.type === 'MUTUAL_EXCLUSION')
    return { memberIds: form.value.memberIds.map(Number) };
  return {
    ifMemberId: Number(form.value.ifMemberId),
    requireMemberIds: form.value.requireMemberIds.map(Number),
  };
}
function summary(constraint: Constraint) {
  const values = constraint.parameters as {
    measure?: string;
    max?: number;
    memberIds?: number[];
    ifMemberId?: number;
    requireMemberIds?: number[];
  };
  const labels =
    constraint.relationType === 'USER_ROLE' ? roleMembers.value : permissionMembers.value;
  if (constraint.type === 'CARDINALITY')
    return `${MEASURE_LABELS[values.measure ?? ''] ?? values.measure ?? ''} ≤ ${values.max ?? ''}`;
  if (constraint.type === 'MUTUAL_EXCLUSION')
    return `互斥 ${(values.memberIds ?? []).map((id) => labelOf(labels, String(id))).join('、')}`;
  return `${labelOf(labels, String(values.ifMemberId ?? ''))} 依赖 ${(values.requireMemberIds ?? [])
    .map((id) => labelOf(labels, String(id)))
    .join('、')}`;
}
function edit(constraint: Constraint) {
  const values = constraint.parameters as {
    measure?: string;
    max?: number;
    memberIds?: number[];
    ifMemberId?: number;
    requireMemberIds?: number[];
  };
  editing.value = constraint;
  form.value = {
    key: constraint.key,
    name: constraint.name,
    type: constraint.type,
    relationType: constraint.relationType,
    scopeType: constraint.scopeType,
    scopeRef: constraint.scopeRef ?? '',
    measure: values.measure ?? 'ROLES_PER_USER',
    max: values.max ?? 1,
    memberIds: (values.memberIds ?? []).map(String),
    ifMemberId: values.ifMemberId === undefined ? '' : String(values.ifMemberId),
    requireMemberIds: (values.requireMemberIds ?? []).map(String),
    enabled: constraint.enabled,
    description: constraint.description ?? '',
  };
}
function cancel() {
  editing.value = null;
  form.value = blank();
}
function validateForm() {
  if (form.value.type === 'CARDINALITY') {
    const max = Number(form.value.max);
    if (!Number.isInteger(max) || max < 0 || max > 1000000) return '上限必须为 0 至 1000000 的整数';
  }
  if (form.value.type === 'MUTUAL_EXCLUSION') {
    const ids = form.value.memberIds;
    if (ids.length < 2) return '互斥约束至少需要两个成员';
    if (new Set(ids).size !== ids.length) return '互斥成员不能重复';
  }
  if (form.value.type === 'COEXISTENCE') {
    if (!form.value.ifMemberId) return '请选择主体成员';
    if (form.value.requireMemberIds.length === 0) return '请选择依赖成员';
    if (new Set(form.value.requireMemberIds).size !== form.value.requireMemberIds.length)
      return '依赖成员不能重复';
    if (form.value.requireMemberIds.includes(form.value.ifMemberId))
      return '主体成员不能同时作为依赖成员';
  }
  if (form.value.scopeType !== 'GLOBAL' && !form.value.scopeRef) return '请选择作用域对象';
  return '';
}
async function save() {
  error.value = validateForm();
  if (error.value) return;
  await run(async () => {
    const body = {
      name: form.value.name,
      parameters: parameters(),
      enabled: form.value.enabled,
      description: form.value.description,
    };
    if (editing.value) {
      await request(`/api/constraints/${editing.value.id}`, 'PATCH', body);
    } else {
      await request('/api/constraints', 'POST', {
        key: form.value.key,
        type: form.value.type,
        relationType: form.value.relationType,
        scopeType: form.value.scopeType,
        scopeRef: form.value.scopeType === 'GLOBAL' ? null : Number(form.value.scopeRef),
        ...body,
      });
    }
    editing.value = null;
    form.value = blank();
    await load();
  });
}
async function toggle(constraint: Constraint) {
  await run(async () => {
    await request(`/api/constraints/${constraint.id}`, 'PATCH', {
      enabled: !constraint.enabled,
    });
    await load();
  });
}
async function remove(constraint: Constraint) {
  if (!confirm(`删除约束 ${constraint.name}？已有授权不会回滚，但后续写入不再检查该约束。`)) return;
  await run(async () => {
    await request(`/api/constraints/${constraint.id}`, 'DELETE');
    if (editing.value?.id === constraint.id) cancel();
    await load();
  });
}
onMounted(() =>
  run(async () => {
    await load();
    await loadOptions();
  }),
);
</script>
<template>
  <h2>关系约束</h2>
  <p>基数、互斥与共现约束在写入用户角色或角色权限关系时求值，违规写入返回 409。</p>
  <p v-if="error" role="alert" class="error">{{ error }}</p>
  <p v-if="optionsError" role="status" class="muted">{{ optionsError }}</p>
  <div class="table-wrap">
    <table>
      <thead>
        <tr>
          <th>标识</th>
          <th>名称</th>
          <th>类型</th>
          <th>关系</th>
          <th>作用域</th>
          <th>参数</th>
          <th>状态</th>
          <th>操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="constraint in constraints" :key="constraint.id">
          <td>
            <code>{{ constraint.key }}</code>
          </td>
          <td>{{ constraint.name }}</td>
          <td>{{ TYPE_LABELS[constraint.type] ?? constraint.type }}</td>
          <td>{{ RELATION_LABELS[constraint.relationType] ?? constraint.relationType }}</td>
          <td>
            {{ SCOPE_LABELS[constraint.scopeType] ?? constraint.scopeType
            }}<template v-if="constraint.scopeRef"> #{{ constraint.scopeRef }}</template>
          </td>
          <td>{{ summary(constraint) }}</td>
          <td>{{ constraint.enabled ? '启用' : '停用' }}</td>
          <td>
            <button class="btn btn-sm" :disabled="busy" @click="edit(constraint)">编辑</button
            ><button class="btn btn-sm" :disabled="busy" @click="toggle(constraint)">
              {{ constraint.enabled ? '停用' : '启用' }}</button
            ><button class="btn btn-danger btn-sm" :disabled="busy" @click="remove(constraint)">
              删除
            </button>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
  <div class="pager">
    <button
      class="btn btn-sm"
      :disabled="busy || page === 0"
      @click="
        page--;
        run(load);
      "
    >
      上一页</button
    ><span>第 {{ page + 1 }} 页 共 {{ total }} 条</span
    ><button
      class="btn btn-sm"
      :disabled="busy || (page + 1) * PAGE_SIZE >= total"
      @click="
        page++;
        run(load);
      "
    >
      下一页
    </button>
  </div>
  <form @submit.prevent="save">
    <h3>{{ editing ? '编辑约束' : '新建约束' }}</h3>
    <label
      >标识<input
        v-model.trim="form.key"
        required
        maxlength="64"
        :disabled="Boolean(editing)" /></label
    ><label>名称<input v-model.trim="form.name" required maxlength="100" /></label
    ><label
      >类型<select v-model="form.type" :disabled="Boolean(editing)" @change="changeType">
        <option v-for="(label, value) in TYPE_LABELS" :key="value" :value="value">
          {{ label }}
        </option>
      </select></label
    ><label
      >关系<select
        v-model="form.relationType"
        :disabled="Boolean(editing)"
        @change="changeRelation"
      >
        <option v-for="(label, value) in RELATION_LABELS" :key="value" :value="value">
          {{ label }}
        </option>
      </select></label
    ><label
      >作用域<select
        v-model="form.scopeType"
        :disabled="Boolean(editing)"
        @change="form.scopeRef = ''"
      >
        <option v-for="(label, value) in SCOPE_LABELS" :key="value" :value="value">
          {{ label }}
        </option>
      </select></label
    ><label v-if="form.scopeType !== 'GLOBAL'"
      >作用域编号<select v-model="form.scopeRef" required :disabled="Boolean(editing)">
        <option value="">请选择</option>
        <option v-for="option in scopeRefs" :key="option.id" :value="option.id">
          {{ option.label }}
        </option>
      </select></label
    >
    <template v-if="form.type === 'CARDINALITY'">
      <label
        >度量<select v-model="form.measure">
          <option v-for="measure in measures" :key="measure" :value="measure">
            {{ MEASURE_LABELS[measure] }}
          </option>
        </select></label
      ><label
        >上限<input v-model.number="form.max" type="number" min="0" max="1000000" required
      /></label>
    </template>
    <template v-else-if="form.type === 'MUTUAL_EXCLUSION'">
      <label
        >互斥成员<select v-model="form.memberIds" multiple size="6" required>
          <option v-for="option in members" :key="option.id" :value="option.id">
            {{ option.label }}
          </option>
        </select></label
      >
    </template>
    <template v-else>
      <label
        >主体成员<select v-model="form.ifMemberId" required>
          <option value="">请选择</option>
          <option v-for="option in members" :key="option.id" :value="option.id">
            {{ option.label }}
          </option>
        </select></label
      ><label
        >依赖成员<select v-model="form.requireMemberIds" multiple size="6" required>
          <option v-for="option in members" :key="option.id" :value="option.id">
            {{ option.label }}
          </option>
        </select></label
      >
    </template>
    <label class="checkbox-label"><input v-model="form.enabled" type="checkbox" />启用</label
    ><label>说明<textarea v-model.trim="form.description" maxlength="255"></textarea></label
    ><button class="btn btn-primary" :disabled="busy">保存</button
    ><button type="button" class="btn btn-ghost" :disabled="busy" @click="cancel">取消</button>
  </form>
</template>
