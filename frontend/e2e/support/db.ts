import fs from 'node:fs';
import path from 'node:path';
import mysql, { type Pool, type RowDataPacket } from 'mysql2/promise';
import { DB } from './env';

const TABLES = [
  'rbac_constraint',
  'login_session',
  'role_inheritance',
  'user_role',
  'role_permission',
  'permission',
  'business_system',
  'app_user',
  'department_role',
  'role',
  'department',
];

function resolveFromCwd(...candidates: string[]): string {
  const found = candidates.map((item) => path.resolve(process.cwd(), item)).find(fs.existsSync);
  if (!found) throw new Error(`找不到测试数据文件：${candidates.join(' 或 ')}`);
  return found;
}

const DEMO_SQL = resolveFromCwd('../deploy/mysql/demo.sql', 'deploy/mysql/demo.sql');
const FIXTURES_SQL = resolveFromCwd(
  'e2e/support/fixtures.sql',
  'frontend/e2e/support/fixtures.sql',
);
const ROUND3_SQL = resolveFromCwd(
  '../deploy/mysql/round3-demo.sql',
  'deploy/mysql/round3-demo.sql',
);

let pool: Pool | undefined;

function connection(): Pool {
  pool ??= mysql.createPool({
    ...DB,
    charset: 'utf8mb4',
    multipleStatements: true,
    waitForConnections: true,
    connectionLimit: 4,
  });
  return pool;
}

/** 重建空库并载入演示数据与 E2E 专用数据。 */
export async function resetDatabase(): Promise<void> {
  const sql = [
    'SET FOREIGN_KEY_CHECKS=0;',
    ...TABLES.map((table) => `TRUNCATE TABLE \`${table}\`;`),
    'SET FOREIGN_KEY_CHECKS=1;',
    "SET @demo_phone='13800000000';",
    fs.readFileSync(DEMO_SQL, 'utf8'),
    fs.readFileSync(FIXTURES_SQL, 'utf8'),
    fs.readFileSync(ROUND3_SQL, 'utf8'),
  ].join('\n');
  await connection().query(sql);
  // 重建后密码哈希和 HMAC 为空，调用仅测试环境开放的回填入口。
  const api = process.env.E2E_API_URL ?? 'http://127.0.0.1:18080';
  const backfill = await fetch(`${api}/test-support/backfill`, { method: 'POST' });
  if (!backfill.ok) throw new Error(`测试数据回填失败：${backfill.status}`);
}

/** 查询多行，供测试直接核对数据库落库结果。 */
export async function rows<T = RowDataPacket>(sql: string, values: unknown[] = []): Promise<T[]> {
  const [result] = await connection().query<RowDataPacket[]>(sql, values);
  return result as unknown as T[];
}

/** 查询单值，例如计数或最大编号。 */
export async function scalar<T = number>(sql: string, values: unknown[] = []): Promise<T> {
  const [result] = await connection().query<RowDataPacket[]>(sql, values);
  return Object.values(result[0] ?? {})[0] as T;
}

export async function closeDatabase(): Promise<void> {
  if (!pool) return;
  const current = pool;
  pool = undefined;
  await current.end();
}
