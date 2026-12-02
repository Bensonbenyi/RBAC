import { expect, type Page } from '@playwright/test';
import { scalar } from './db';
import { ADMIN } from './env';

export interface LoginInput {
  username?: string;
  password?: string;
  systems?: string[];
}

/** 通过页面表单登录并等待个人资料页出现。 */
export async function login(
  page: Page,
  username = ADMIN.username,
  password = ADMIN.password,
): Promise<void> {
  await page.goto('/');
  await page.getByLabel('用户名').fill(username);
  await page.getByLabel('手机号').fill(password);
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('heading', { name: '个人资料' })).toBeVisible();
}

/** 提交页面登录表单并断言错误提示。 */
export async function loginAndExpectError(
  page: Page,
  username: string,
  password: string,
  expected: RegExp,
): Promise<void> {
  await page.goto('/');
  await page.getByLabel('用户名').fill(username);
  await page.getByLabel('手机号').fill(password);
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page.getByRole('alert')).toHaveText(expected);
}

/** 点击顶部菜单并等待目标页标题。 */
export async function openMenu(
  page: Page,
  menu: string,
  path: string,
  heading: string,
): Promise<void> {
  await page.getByRole('button', { name: menu, exact: true }).click();
  await expect(page).toHaveURL(new RegExp(`${path.replaceAll('/', '\\/')}$`));
  await expect(page.getByRole('heading', { name: heading })).toBeVisible();
}

/** 读取浏览器会话中的访问令牌。 */
export async function sessionToken(page: Page): Promise<string> {
  const token = await page.evaluate(() => sessionStorage.getItem('rbac-token'));
  if (!token) throw new Error('浏览器会话中没有访问令牌');
  return token;
}

/** 直接调用接口登录，返回 Bearer 令牌。 */
export async function apiLogin(page: Page, input: LoginInput = {}): Promise<string> {
  const response = await page.request.post('/auth/login', {
    data: {
      username: input.username ?? ADMIN.username,
      password: input.password ?? ADMIN.password,
      systems: input.systems ?? ['rbac'],
    },
  });
  expect(response.status(), await response.text()).toBe(200);
  return (await response.json()).accessToken as string;
}

export function bearer(token: string): Record<string, string> {
  return { Authorization: `Bearer ${token}` };
}

/** 断言当前页面的表格正文行数与数据库推导值一致。 */
export async function expectTableRows(page: Page, count: number): Promise<void> {
  await expect(page.locator('tbody tr')).toHaveCount(count);
}

/** 轮询数据库单值，等待界面操作触发的写入提交。 */
export async function expectScalar(
  sql: string,
  values: unknown[],
  expected: unknown,
): Promise<void> {
  await expect.poll(() => scalar(sql, values)).toBe(expected);
}
