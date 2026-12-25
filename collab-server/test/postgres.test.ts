import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import type { QueryResult, QueryResultRow } from 'pg'
import {
  type ClientLike,
  createPool,
  DEFAULT_IDLE_IN_TRANSACTION_TIMEOUT_MS,
  DEFAULT_STATEMENT_TIMEOUT_MS,
  type PoolLike,
  withTransaction,
} from '../src/postgres.js'
import { silentLogger } from './support.js'

function emptyResult<
  R extends QueryResultRow = QueryResultRow,
>(): QueryResult<R> {
  return {
    rows: [],
    rowCount: 0,
    command: 'SELECT',
    oid: 0,
    fields: [],
  } as QueryResult<R>
}

describe('Postgres 连接池配置', () => {
  it('默认配置 statement_timeout 与 idle_in_transaction_session_timeout，防止慢查询耗尽连接池', async () => {
    const pool = createPool(
      'postgres://postgres:postgres@127.0.0.1:5432/leo',
      silentLogger(),
    )
    try {
      assert.equal(pool.options.statement_timeout, DEFAULT_STATEMENT_TIMEOUT_MS)
      assert.equal(
        pool.options.idle_in_transaction_session_timeout,
        DEFAULT_IDLE_IN_TRANSACTION_TIMEOUT_MS,
      )
      assert.equal(pool.options.max, 10)
    } finally {
      await pool.end()
    }
  })

  it('支持自定义 statement_timeout 覆盖默认值', async () => {
    const pool = createPool(
      'postgres://postgres:postgres@127.0.0.1:5432/leo',
      silentLogger(),
      5,
      { statementTimeoutMs: 3_000, idleInTransactionSessionTimeoutMs: 8_000 },
    )
    try {
      assert.equal(pool.options.statement_timeout, 3_000)
      assert.equal(pool.options.idle_in_transaction_session_timeout, 8_000)
      assert.equal(pool.options.max, 5)
    } finally {
      await pool.end()
    }
  })
})

describe('withTransaction 连接回收与防毒化', () => {
  it('正常提交：release 不传错误（健康连接归还连接池）', async () => {
    const releaseCalls: unknown[][] = []
    const queries: string[] = []
    const client: ClientLike = {
      async query<R extends QueryResultRow = QueryResultRow>(text: string) {
        queries.push(text)
        return emptyResult<R>()
      },
      release(...args: unknown[]) {
        releaseCalls.push(args)
      },
    }
    const pool: PoolLike = {
      query: client.query,
      connect: async () => client,
      end: async () => {},
    }

    const value = await withTransaction(pool, async () => 'ok')

    assert.equal(value, 'ok')
    assert.deepEqual(queries, ['BEGIN', 'COMMIT'])
    assert.deepEqual(releaseCalls, [[]])
  })

  it('业务失败但 ROLLBACK 成功：归还健康连接并抛出原错', async () => {
    const releaseCalls: unknown[][] = []
    const queries: string[] = []
    const client: ClientLike = {
      async query<R extends QueryResultRow = QueryResultRow>(text: string) {
        queries.push(text)
        return emptyResult<R>()
      },
      release(...args: unknown[]) {
        releaseCalls.push(args)
      },
    }
    const pool: PoolLike = {
      query: client.query,
      connect: async () => client,
      end: async () => {},
    }

    await assert.rejects(
      withTransaction(pool, async () => {
        throw new Error('business failure')
      }),
      /business failure/,
    )

    assert.deepEqual(queries, ['BEGIN', 'ROLLBACK'])
    assert.deepEqual(releaseCalls, [[]])
  })

  it('ROLLBACK 失败：向 release 传入 rollbackError 销毁已毒化连接，且仍抛出原始业务错误', async () => {
    const releaseCalls: unknown[][] = []
    const rollbackError = new Error('connection terminated unexpectedly')
    const client: ClientLike = {
      async query<R extends QueryResultRow = QueryResultRow>(text: string) {
        if (text === 'ROLLBACK') throw rollbackError
        return emptyResult<R>()
      },
      release(...args: unknown[]) {
        releaseCalls.push(args)
      },
    }
    const pool: PoolLike = {
      query: client.query,
      connect: async () => client,
      end: async () => {},
    }

    await assert.rejects(
      withTransaction(pool, async () => {
        throw new Error('query timeout')
      }),
      /query timeout/,
    )

    assert.equal(releaseCalls.length, 1)
    assert.equal(releaseCalls[0]?.[0], rollbackError)
  })

  it('ROLLBACK 抛出非 Error 值：向 release 传入 true 销毁连接', async () => {
    const releaseCalls: unknown[][] = []
    const client: ClientLike = {
      async query<R extends QueryResultRow = QueryResultRow>(text: string) {
        if (text === 'ROLLBACK') throw 'socket closed'
        return emptyResult<R>()
      },
      release(...args: unknown[]) {
        releaseCalls.push(args)
      },
    }
    const pool: PoolLike = {
      query: client.query,
      connect: async () => client,
      end: async () => {},
    }

    await assert.rejects(
      withTransaction(pool, async () => {
        throw new Error('original error')
      }),
      /original error/,
    )

    assert.deepEqual(releaseCalls, [[true]])
  })
})
