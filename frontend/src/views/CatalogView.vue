<script setup lang="ts">
import { ref, computed, onMounted } from 'vue';
import { request, allPages, PAGE_SIZE, type Page, type Named, type System } from '../auth';
const props = defineProps<{ kind: 'systems' | 'permissions' }>();
interface Entry extends Named {
  systemKey?: string;
  code?: string;
}
interface TreeNode {
  key: string;
  segment: string;
  permission?: Entry;
  children: TreeNode[];
}
interface TreeRow {
  key: string;
  id: string;
  name: string;
  code: string;
  depth: number;
  hasChildren: boolean;
  collapsed: boolean;
}
const titles = { systems: '业务系统', permissions: '权限目录' };
const rows = ref<Entry[]>([]),
  page = ref(0),
  total = ref(0),
  systems = ref<System[]>([]),
  systemId = ref(''),
  error = ref(''),
  busy = ref(false);
const tree = ref<TreeNode[]>([]),
  treeTotal = ref(0),
  collapsed = ref(new Set<string>());
function buildTree(items: Entry[]) {
  const roots: TreeNode[] = [];
  const nodes = new Map<string, TreeNode>();
  for (const item of items) {
    const segments = (item.code || '').split('.').filter(Boolean);
    let parent = roots;
    let path = '';
    let node: TreeNode | undefined;
    for (const segment of segments) {
      path = path ? `${path}.${segment}` : segment;
      let current = nodes.get(path);
      if (!current) {
        current = { key: path, segment, children: [] };
        nodes.set(path, current);
        parent.push(current);
      }
      node = current;
      parent = current.children;
    }
    if (node) node.permission = item;
  }
  const sort = (list: TreeNode[]) => {
    list.sort((a, b) => a.segment.localeCompare(b.segment));
    list.forEach((item) => sort(item.children));
  };
  sort(roots);
  return roots;
}
const permissionRows = computed(() => {
  const result: TreeRow[] = [];
  const walk = (nodes: TreeNode[], depth: number) => {
    for (const node of nodes) {
      const isCollapsed = collapsed.value.has(node.key);
      result.push({
        key: node.key,
        id: node.permission?.id || '',
        name: node.permission?.name || node.segment,
        code: node.key,
        depth,
        hasChildren: node.children.length > 0,
        collapsed: isCollapsed,
      });
      if (node.children.length && !isCollapsed) walk(node.children, depth + 1);
    }
  };
  walk(tree.value, 0);
  return result;
});
function toggle(key: string) {
  const next = new Set(collapsed.value);
  if (next.has(key)) next.delete(key);
  else next.add(key);
  collapsed.value = next;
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
  if (props.kind === 'permissions') {
    if (!systemId.value) {
      tree.value = [];
      treeTotal.value = 0;
      return;
    }
    const items = await allPages<Entry>(`/api/systems/${systemId.value}/permissions`);
    tree.value = buildTree(items);
    treeTotal.value = items.length;
    return;
  }
  const data = await request<Page<Entry>>(`/api/systems?page=${page.value}&size=${PAGE_SIZE}`);
  rows.value = data.items;
  total.value = data.total;
}
onMounted(() =>
  run(async () => {
    if (props.kind === 'permissions') {
      systems.value = await allPages<System>('/api/systems/options');
      systemId.value = systems.value[0]?.id || '';
    }
    await load();
  }),
);
</script>
<template>
  <h2>{{ titles[kind] }}</h2>
  <p v-if="error" role="alert" class="error">{{ error }}</p>
  <label v-if="kind === 'permissions'"
    >所属系统<select
      v-model="systemId"
      :disabled="busy"
      @change="
        page = 0;
        run(load);
      "
    >
      <option v-for="system in systems" :key="system.id" :value="system.id">
        {{ system.name }}
      </option>
    </select></label
  >
  <template v-if="kind === 'permissions'">
    <div class="table-wrap">
      <table class="permission-tree">
        <thead>
          <tr>
            <th>编号</th>
            <th>名称</th>
            <th>标识或编码</th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="row in permissionRows"
            :key="row.key"
            :class="{ 'tree-group': row.hasChildren }"
          >
            <td>{{ row.id }}</td>
            <td>
              <span class="tree-indent" :style="{ paddingLeft: `${row.depth * 18}px` }">
                <button
                  v-if="row.hasChildren"
                  type="button"
                  class="tree-toggle"
                  :aria-expanded="!row.collapsed"
                  :aria-label="`${row.collapsed ? '展开' : '折叠'} ${row.name}`"
                  @click="toggle(row.key)"
                >
                  <span class="tree-caret" :class="{ open: !row.collapsed }"></span>
                </button>
                <span v-else class="tree-spacer" aria-hidden="true"></span>
                <span>{{ row.name }}</span>
              </span>
            </td>
            <td>{{ row.code }}</td>
          </tr>
        </tbody>
      </table>
    </div>
    <p class="catalog-count">共 {{ treeTotal }} 个权限</p>
  </template>
  <template v-else>
    <div class="table-wrap">
      <table>
        <thead>
          <tr>
            <th>编号</th>
            <th>名称</th>
            <th>标识或编码</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td>{{ row.id }}</td>
            <td>{{ row.name }}</td>
            <td>{{ row.systemKey || row.code }}</td>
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
  </template>
</template>
