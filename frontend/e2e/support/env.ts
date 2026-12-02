export const ADMIN = { username: 'admin', password: '13800000000' };

export const DB = {
  host: process.env.E2E_DB_HOST ?? '127.0.0.1',
  port: Number(process.env.E2E_DB_PORT ?? 13306),
  user: process.env.E2E_DB_USER ?? 'rbac',
  password: process.env.E2E_DB_PASSWORD ?? 'rbac_e2e_password',
  database: process.env.E2E_DB_NAME ?? 'rbac_e2e',
};
