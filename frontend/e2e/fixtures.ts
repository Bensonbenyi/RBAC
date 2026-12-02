import { test as base, expect } from '@playwright/test';
import { closeDatabase, resetDatabase } from './support/db';

/**
 * 每个 E2E 用例开始前清空数据库并重新导入演示数据与专用测试数据。
 * 用例之间不共享写入结果，数据库断言因此可以精确到行。
 */
export const test = base.extend<{ database: void }>({
  database: [
    async ({}, use) => {
      await resetDatabase();
      await use();
    },
    { auto: true },
  ],
});

test.afterAll(async () => {
  await closeDatabase();
});

export { expect };
