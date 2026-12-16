<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { auth, request, PAGE_SIZE, type AuditLog, type Page } from '../auth';

const EVENT_TYPES = [
  'LOGIN_SUCCESS',
  'LOGIN_FAILURE',
  'LOGOUT',
  'PASSWORD_CHANGED',
  'USER_ROLE_ASSIGNED',
  'USER_ROLE_REVOKED',
  'ROLE_PERMISSION_GRANTED',
  'ROLE_PERMISSION_REVOKED',
  'ROLE_INHERITANCE_ADDED',
  'ROLE_INHERITANCE_REMOVED',
  'CONSTRAINT_CREATED',
  'CONSTRAINT_UPDATED',
  'CONSTRAINT_DELETED',
  'AUTHORIZATION_DENIED',
  'INTEGRITY_VIOLATION',
  'AUDIT_UNAVAILABLE',
];
const OUTCOMES = ['SUCCESS', 'DENY', 'ERROR'];
const TARGET_TYPES = [
  'USER',
  'ROLE',
  'PERMISSION',
  'USER_ROLE',
  'ROLE_PERMISSION',
  'ROLE_INHERITANCE',
  'CONSTRAINT',
  'SESSION',
  'SYSTEM',
];
const records = ref<AuditLog[]>([]),
  page = ref(0),
  size = ref(PAGE_SIZE),
  total = ref(0),
  from = ref(localInput(new Date(Date.now() - 24 * 60 * 60 * 1000))),
  to = ref(localInput(new Date())),
  eventType = ref(''),
  outcome = ref(''),
  actor = ref(''),
  targetType = ref(''),
  error = ref(''),
  busy = ref(false);
// datetime-local 使用本地时间，提交前转成 UTC ISO 字符串。
function localInput(date: Date) {
  return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
}
function parameters() {
  const params = new URLSearchParams();
  if (from.value) params.set('from', new Date(from.value).toISOString());
  // datetime-local 只有分钟精度，结束时间按所选分钟最后一毫秒处理。
  if (to.value) params.set('to', new Date(new Date(to.value).getTime() + 59_999).toISOString());
  if (eventType.value) params.set('eventType', eventType.value);
  if (outcome.value) params.set('outcome', outcome.value);
  if (actor.value.trim()) params.set('actor', actor.value.trim());
  if (targetType.value) params.set('targetType', targetType.value);
  return params.toString();
}
async function load(next = 0) {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    const data = await request<Page<AuditLog>>(
      `/api/audit-logs?${parameters()}&page=${next}&size=${size.value}`,
    );
    records.value = data.items;
    page.value = data.page;
    total.value = data.total;
  } catch (e) {
    // 保留当前列表，只展示审计服务不可用的原因。
    const message = (e as Error).message;
    error.value = /^503\b/.test(message) ? '审计服务暂不可用，请稍后重试' : message;
  } finally {
    busy.value = false;
  }
}
async function exportCsv() {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    const response = await fetch(`/api/audit-logs/export?${parameters()}&format=csv`, {
      headers: auth.token ? { Authorization: `Bearer ${auth.token}` } : {},
    });
    if (!response.ok) {
      const problem = await response.json().catch(() => ({ message: '导出失败' }));
      if (response.status === 503) {
        throw new Error('审计服务暂不可用，请稍后重试');
      }
      throw new Error(`${response.status} ${problem.message || '导出失败'}`);
    }
    const blob = await response.blob();
    const disposition = response.headers.get('Content-Disposition') ?? '';
    const matched = /filename="?([^";]+)"?/i.exec(disposition);
    const link = document.createElement('a');
    link.href = URL.createObjectURL(blob);
    link.download = matched ? matched[1].replace(/["']/g, '').trim() : 'audit.csv';
    link.click();
    URL.revokeObjectURL(link.href);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
function operator(record: AuditLog) {
  return record.actorUsername || record.actorId || '—';
}
function time(record: AuditLog) {
  return new Date(record.occurredAt).toLocaleString('zh-CN', { hour12: false });
}
onMounted(() => load(0));
</script>
<template>
  <h2>审计日志</h2>
  <p>登录、退出、授权变更、约束拒绝和完整性失败按权限范围查询；CSV 不导出变更前后字段。</p>
  <p v-if="error" role="alert" class="error">{{ error }}</p>
  <form @submit.prevent="load(0)">
    <label>开始时间<input v-model="from" type="datetime-local" /></label>
    <label>结束时间<input v-model="to" type="datetime-local" /></label>
    <label
      >事件类型<select v-model="eventType">
        <option value="">全部</option>
        <option v-for="type in EVENT_TYPES" :key="type" :value="type">{{ type }}</option>
      </select></label
    >
    <label
      >结果<select v-model="outcome">
        <option value="">全部</option>
        <option v-for="result in OUTCOMES" :key="result" :value="result">{{ result }}</option>
      </select></label
    >
    <label>操作者<input v-model.trim="actor" maxlength="128" placeholder="账号或编号" /></label>
    <label
      >目标类型<select v-model="targetType">
        <option value="">全部</option>
        <option v-for="type in TARGET_TYPES" :key="type" :value="type">{{ type }}</option>
      </select></label
    >
    <label
      >每页<select v-model.number="size" @change="load(0)">
        <option :value="20">20</option>
        <option :value="50">50</option>
        <option :value="100">100</option>
      </select></label
    >
    <button class="btn btn-primary" :disabled="busy">查询</button>
    <button type="button" class="btn" :disabled="busy" @click="exportCsv">导出 CSV</button>
  </form>
  <div class="table-wrap" tabindex="0">
    <table>
      <thead>
        <tr>
          <th>时间</th>
          <th>事件</th>
          <th>结果</th>
          <th>操作者</th>
          <th>部门</th>
          <th>目标</th>
          <th>原因码</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="record in records" :key="record.id">
          <td>{{ time(record) }}</td>
          <td>{{ record.eventType }}</td>
          <td>{{ record.outcome }}</td>
          <td>{{ operator(record) }}</td>
          <td>{{ record.actorDepartmentId ?? '—' }}</td>
          <td>{{ record.targetType }} {{ record.targetId }}</td>
          <td>{{ record.reasonCode ?? '—' }}</td>
        </tr>
      </tbody>
    </table>
  </div>
  <p v-if="!busy && !error && records.length === 0" class="muted">没有符合条件的审计记录</p>
  <div class="pager">
    <button class="btn btn-sm" :disabled="busy || page === 0" @click="load(page - 1)">上一页</button
    ><span>第 {{ page + 1 }} 页 共 {{ total }} 条</span
    ><button
      class="btn btn-sm"
      :disabled="busy || (page + 1) * size >= total"
      @click="load(page + 1)"
    >
      下一页
    </button>
  </div>
</template>
