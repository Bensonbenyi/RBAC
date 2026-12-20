<script setup lang="ts">
import type { DepartmentNode } from '../auth';

withDefaults(
  defineProps<{
    node: DepartmentNode;
    depth?: number;
    selectedId?: string | null;
    select: (node: DepartmentNode) => void;
  }>(),
  { depth: 0, selectedId: null },
);
</script>

<template>
  <li :class="{ 'tree-selected': selectedId === node.id }">
    <details v-if="node.children.length" :open="depth === 0">
      <summary>
        <span>{{ node.name }}（{{ node.id }}）</span>
        <button
          type="button"
          class="btn btn-ghost btn-sm tree-node-select"
          :aria-label="`查看部门 ${node.name}`"
          @click.stop.prevent="select(node)"
        >
          查看
        </button>
      </summary>
      <ul>
        <DepartmentBranch
          v-for="child in node.children"
          :key="child.id"
          :node="child"
          :depth="depth + 1"
          :selected-id="selectedId"
          :select="select"
        />
      </ul>
    </details>
    <span v-else class="tree-leaf">
      <span>{{ node.name }}（{{ node.id }}）</span>
      <button
        type="button"
        class="btn btn-ghost btn-sm tree-node-select"
        :aria-label="`查看部门 ${node.name}`"
        @click.stop="select(node)"
      >
        查看
      </button>
    </span>
  </li>
</template>
