<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { auth, refresh, request } from '../auth';

const error = ref('');
const currentPassword = ref('');
const newPassword = ref('');
const confirmPassword = ref('');
const passwordError = ref('');
const passwordMessage = ref('');
const busy = ref(false);

function byteLength(value: string) {
  return new TextEncoder().encode(value).length;
}

async function changePassword() {
  if (busy.value) return;
  passwordError.value = '';
  passwordMessage.value = '';
  if (!currentPassword.value || !newPassword.value || !confirmPassword.value) {
    passwordError.value = '请填写当前密码、新密码和确认新密码';
    return;
  }
  if (byteLength(currentPassword.value) < 8 || byteLength(currentPassword.value) > 72) {
    passwordError.value = '当前密码长度需为 8 至 72 字节';
    return;
  }
  if (byteLength(newPassword.value) < 8 || byteLength(newPassword.value) > 72) {
    passwordError.value = '新密码长度需为 8 至 72 字节';
    return;
  }
  if (newPassword.value === currentPassword.value) {
    passwordError.value = '新密码不能与当前密码相同';
    return;
  }
  if (newPassword.value !== confirmPassword.value) {
    passwordError.value = '两次输入的新密码不一致';
    return;
  }
  busy.value = true;
  try {
    await request('/auth/password', 'PUT', {
      currentPassword: currentPassword.value,
      newPassword: newPassword.value,
    });
    currentPassword.value = '';
    newPassword.value = '';
    confirmPassword.value = '';
    passwordMessage.value = '密码已修改，其他设备的会话已退出';
  } catch (cause) {
    passwordError.value = (cause as Error).message;
  } finally {
    busy.value = false;
  }
}

onMounted(async () => {
  try {
    await refresh();
  } catch (cause) {
    error.value = (cause as Error).message;
  }
});
</script>

<template>
  <h2>个人资料</h2>
  <p v-if="error" role="alert" class="error">{{ error }}</p>
  <dl v-if="auth.me">
    <dt>姓名</dt>
    <dd>{{ auth.me.name }}</dd>
    <dt>用户名</dt>
    <dd>{{ auth.me.no }}</dd>
    <dt>所属部门编号</dt>
    <dd>{{ auth.me.departmentId }}</dd>
  </dl>
  <section>
    <h3>修改密码</h3>
    <form @submit.prevent="changePassword">
      <label
        >当前密码<input
          v-model="currentPassword"
          type="password"
          required
          minlength="8"
          maxlength="72"
          autocomplete="current-password" /></label
      ><label
        >新密码<input
          v-model="newPassword"
          type="password"
          required
          minlength="8"
          maxlength="72"
          autocomplete="new-password" /></label
      ><label
        >确认新密码<input
          v-model="confirmPassword"
          type="password"
          required
          minlength="8"
          maxlength="72"
          autocomplete="new-password" /></label
      ><button class="btn btn-primary" :disabled="busy">
        {{ busy ? '提交中' : '修改密码' }}
      </button>
    </form>
    <p v-if="passwordError" role="alert" class="error">{{ passwordError }}</p>
    <p v-if="passwordMessage" role="status" class="muted">{{ passwordMessage }}</p>
  </section>
</template>
