/**
 * Postgres 连接与事务工具。
 *
 * <p>连接串只从配置来（`DATABASE_URL`），代码里没有任何账号密码字面量。
 * 事务用 `BEGIN/COMMIT/ROLLBACK` 显式包住物化写入：物化必须「要么全做、要么全不做」，
 * 否则会出现「版本号加了、条目没写」的中间态。</p>
 */

import { Pool, type QueryResult, type QueryResultRow } from 'pg'
import type { Logger } from './logger.js'

/** 最小查询能力：`Pool` 与 `PoolClient` 都满足，测试可注入假实现。 */
export interface Queryable {
  query<R extends QueryResultRow = QueryResultRow>(
    text: string,
    values?: unknown[],
  ): Promise<QueryResult<R>>
}

export interface ClientLike extends Queryable {
  release?: (err?: Error | boolean) => void
}

export interface PoolLike extends Queryable {
  connect(): Promise<ClientLike>
  end(): Promise<void>
}

/** 单条 SQL 语句超时（毫秒）：防止慢查询或锁等待把连接池耗尽。 */
export const DEFAULT_STATEMENT_TIMEOUT_MS = 10_000

/** 事务内空闲超时（毫秒）：防止异常悬挂事务长期占锁。 */
export const DEFAULT_IDLE_IN_TRANSACTION_TIMEOUT_MS = 30_000

export interface CreatePoolOptions {
  statementTimeoutMs?: number
  idleInTransactionSessionTimeoutMs?: number
}

export function createPool(
  databaseUrl: string,
  logger: Logger,
  maxConnections = 10,
  options: CreatePoolOptions = {},
): Pool {
  const pool = new Pool({
    connectionString: databaseUrl,
    max: maxConnections,
    // 边车不是高 QPS 服务：连接空闲 30s 回收足够，避免占着 leo 库的连接数。
    idleTimeoutMillis: 30_000,
    connectionTimeoutMillis: 5_000,
    statement_timeout:
      options.statementTimeoutMs ?? DEFAULT_STATEMENT_TIMEOUT_MS,
    idle_in_transaction_session_timeout:
      options.idleInTransactionSessionTimeoutMs ??
      DEFAULT_IDLE_IN_TRANSACTION_TIMEOUT_MS,
  })
  pool.on('error', (error) => {
    // 空闲连接被服务端断开时 Pool 会抛 error，不接住会让进程退出。
    logger.error('Postgres 空闲连接错误', { error: error.message })
  })
  return pool
}

/** 在显式事务里执行；回调抛错即回滚。 */
export async function withTransaction<T>(
  pool: PoolLike,
  run: (client: ClientLike) => Promise<T>,
): Promise<T> {
  const client = await pool.connect()
  let releaseError: Error | boolean | undefined
  try {
    await client.query('BEGIN')
    const result = await run(client)
    await client.query('COMMIT')
    return result
  } catch (error) {
    try {
      await client.query('ROLLBACK')
    } catch (rollbackError) {
      // ROLLBACK 失败意味着连接已处于未知/中断状态：必须把错误传给 release 销毁连接，
      // 避免将已毒化连接归还给连接池；同时仍抛出原始错误。
      releaseError = rollbackError instanceof Error ? rollbackError : true
    }
    throw error
  } finally {
    if (releaseError !== undefined) {
      client.release?.(releaseError)
    } else {
      client.release?.()
    }
  }
}
