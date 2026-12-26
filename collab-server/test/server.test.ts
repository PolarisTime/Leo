import assert from 'node:assert/strict'
import http from 'node:http'
import { after, before, describe, it } from 'node:test'
import { SignJWT } from 'jose'
import * as Y from 'yjs'
import { loadConfig } from '../src/config.js'
import { CollabAuthError } from '../src/errors.js'
import { SERVER_SYNC_ORIGIN } from '../src/materializer-support.js'
import type { CollabRedis } from '../src/redis.js'
import {
  type CollabServerHandle,
  ConnectionRegistry,
  createCollabServer,
} from '../src/server.js'
import { MemoryStore } from '../src/store/memory-store.js'
import { silentLogger } from './support.js'

const TEST_JWT_SECRET = 'test-secret-at-least-16-chars-long'

function testConfig() {
  const config = loadConfig({
    NODE_ENV: 'test',
    COLLAB_JWT_SECRET: TEST_JWT_SECRET,
    COLLAB_STORE: 'memory',
    COLLAB_BOOTSTRAP_FROM_SQL: '1',
  })
  // 端口 0：由内核分配空闲端口，测试之间不会互相抢端口。
  return { ...config, port: 0, host: '127.0.0.1' }
}

async function signRoomToken(room: string, userId = '9001'): Promise<string> {
  return new SignJWT({ room, perm: 'write', name: 'tester' })
    .setProtectedHeader({ alg: 'HS256' })
    .setSubject(userId)
    .setIssuedAt()
    .setExpirationTime('10m')
    .sign(new TextEncoder().encode(TEST_JWT_SECRET))
}

interface UpgradeProbe {
  statusCode: number | undefined
  upgraded: boolean
}

/** 发一个 WebSocket 升级请求（不实现协议，只验证升级阶段的准入）。 */
function probeUpgrade(port: number, path: string): Promise<UpgradeProbe> {
  return new Promise((resolve, reject) => {
    const request = http.request({
      host: '127.0.0.1',
      port,
      path,
      headers: {
        Connection: 'Upgrade',
        Upgrade: 'websocket',
        'Sec-WebSocket-Key': Buffer.from('0123456789abcdef').toString('base64'),
        'Sec-WebSocket-Version': '13',
      },
    })
    const settle = (probe: UpgradeProbe) => {
      request.destroy()
      resolve(probe)
    }
    request.on('upgrade', (response, socket) => {
      socket.destroy()
      settle({ statusCode: response.statusCode, upgraded: true })
    })
    request.on('response', (response) => {
      response.resume()
      settle({ statusCode: response.statusCode, upgraded: false })
    })
    request.on('error', (error) => {
      // 路径被拒时服务端会写完 404 再断开，部分内核下客户端会先收到 ECONNRESET。
      const code = (error as NodeJS.ErrnoException).code
      if (code === 'ECONNRESET' || code === 'EPIPE') {
        resolve({ statusCode: undefined, upgraded: false })
        return
      }
      reject(error)
    })
    request.end()
  })
}

describe('协作边车 HTTP 面', () => {
  let handle: CollabServerHandle
  let store: MemoryStore
  let port: number

  before(async () => {
    store = new MemoryStore()
    handle = createCollabServer({
      config: testConfig(),
      logger: silentLogger(),
      docStore: store,
      materializeStore: store,
      quoteMaterializeStore: store,
      version: 'test-version',
    })
    await handle.start()
    port = handle.server.address.port
  })

  after(async () => {
    await handle.stop()
  })

  it('/healthz 返回连接数、房间数、物化队列长度', async () => {
    const response = await fetch(`http://127.0.0.1:${port}/healthz`)
    assert.equal(response.status, 200)
    assert.match(
      response.headers.get('content-type') ?? '',
      /application\/json/,
    )
    const payload = (await response.json()) as Record<string, unknown>

    assert.equal(payload.status, 'ok')
    assert.equal(payload.version, 'test-version')
    assert.equal(payload.connections, 0)
    assert.equal(payload.documents, 0)
    assert.deepEqual(payload.persistence, {
      pendingUpdateRooms: 0,
      pendingUpdates: 0,
      storedDocuments: 0,
      appendedUpdates: 0,
      bootstrapCount: 0,
      compactedRooms: 0,
      compactedUpdates: 0,
    })
    assert.equal(
      (payload.materializer as Record<string, unknown>).pendingCells,
      0,
    )
    assert.equal(payload.redis, 'disabled')
  })

  it('其它 HTTP 路径一律 404（本服务只提供 WS + 健康检查）', async () => {
    const root = await fetch(`http://127.0.0.1:${port}/`)
    assert.equal(root.status, 404)
    const random = await fetch(`http://127.0.0.1:${port}/api/v2/anything`)
    assert.equal(random.status, 404)
  })

  it('WebSocket 只允许 /collab 路径', async () => {
    const allowed = await probeUpgrade(port, '/collab')
    assert.equal(allowed.upgraded, true)

    const rejected = await probeUpgrade(port, '/socket')
    assert.equal(rejected.upgraded, false)
    assert.ok(
      rejected.statusCode === 404 || rejected.statusCode === undefined,
      `期望 404，实际 ${String(rejected.statusCode)}`,
    )
  })
})

describe('单用户连接数限制', () => {
  it('超过上限抛 4403，同 socket 重复计数不算新连接', () => {
    const registry = new ConnectionRegistry(2)
    registry.add('user-1', 'socket-a')
    registry.add('user-1', 'socket-a')
    registry.add('user-1', 'socket-b')

    assert.throws(
      () => registry.add('user-1', 'socket-c'),
      (error: unknown) =>
        error instanceof CollabAuthError &&
        error.kind === 'forbidden' &&
        error.code === 4403,
    )

    registry.remove('user-1', 'socket-a')
    registry.add('user-1', 'socket-c')
    assert.equal(registry.size(), 1)
  })

  it('默认配置支持多品牌供应商并发连接（maxConnectionsPerUser=32, throttle=240/min）', () => {
    const defaults = loadConfig({
      NODE_ENV: 'test',
      COLLAB_JWT_SECRET: TEST_JWT_SECRET,
    })
    assert.equal(defaults.maxConnectionsPerUser, 32)
    assert.equal(defaults.throttleMaxConnectionsPerMinute, 240)
    assert.equal(defaults.throttleBanMinutes, 5)
    // 支持 10 个以上品牌同时打开而不撞单用户连接上限
    const registry = new ConnectionRegistry(defaults.maxConnectionsPerUser)
    for (let i = 1; i <= 12; i += 1) {
      registry.add('user-multi-brand', `socket-${i}`)
    }
    assert.equal(registry.size(), 1)
  })
})

describe('报价单物化版本号回写与锁定回退（server 接线）', () => {
  it('quoteMaterializer 物化成功后用 SERVER_SYNC_ORIGIN 将最新 DB version 写回 Y.Doc meta', async () => {
    const sheetId = '380031723435458560'
    const itemId = '380031723435458561'
    const room = `quote-sheet:${sheetId}`
    const store = new MemoryStore({
      quoteSheets: [{ sheetId, version: 3 }],
      quoteItems: [{ itemId, sheetId, lineNo: 1, ton: 10, remark: '初始' }],
    })
    const handle = createCollabServer({
      config: testConfig(),
      logger: silentLogger(),
      docStore: store,
      materializeStore: store,
      quoteMaterializeStore: store,
    })

    const doc = new Y.Doc()
    doc.getMap('meta').set('sheetId', sheetId)
    doc.getMap('meta').set('version', 3)
    const item = new Y.Map<unknown>()
    item.set('ton', 10)
    item.set('remark', '初始')
    doc.getMap<Y.Map<unknown>>('items').set(itemId, item)

    handle.server.hocuspocus.documents.set(room, doc as never)
    await handle.quoteMaterializer.syncOnLoad(room, doc)

    const updateOrigins: unknown[] = []
    doc.on('update', (_update: Uint8Array, origin: unknown) => {
      updateOrigins.push(origin)
    })

    doc.transact(() => item.set('ton', 18), 'client')
    await handle.quoteMaterializer.observe(room, doc, '9001')
    const result = await handle.quoteMaterializer.flushRoom(room)

    assert.deepEqual(result, { version: '4', updated: 1 })
    assert.equal(doc.getMap('meta').get('version'), 4)
    assert.equal(updateOrigins.at(-1), SERVER_SYNC_ORIGIN)

    // SERVER_SYNC_ORIGIN 的更新经 onChange 不会再次触发 observe 入队
    await handle.server.hocuspocus.configuration.onChange?.({
      documentName: room,
      document: doc,
      update: new Uint8Array(),
      context: { userId: '9001', room, writable: true, name: 'tester' },
      transactionOrigin: SERVER_SYNC_ORIGIN,
    } as never)
    assert.equal(handle.quoteMaterializer.metrics().pendingItems, 0)

    handle.server.hocuspocus.documents.delete(room)
    doc.destroy()
    await handle.stop()
  })

  it('锁定报价单改 ton 被拒时，server 接线将 SQL 权威 ton 用 SERVER_SYNC_ORIGIN 回写进 Y.Doc', async () => {
    const sheetId = '380031723435458570'
    const itemId = '380031723435458571'
    const room = `quote-sheet:${sheetId}`
    const store = new MemoryStore({
      quoteSheets: [{ sheetId, version: 1, specQuantityLocked: true }],
      quoteItems: [{ itemId, sheetId, lineNo: 1, ton: 12, remark: '旧' }],
    })
    const handle = createCollabServer({
      config: testConfig(),
      logger: silentLogger(),
      docStore: store,
      materializeStore: store,
      quoteMaterializeStore: store,
    })

    const doc = new Y.Doc()
    doc.getMap('meta').set('sheetId', sheetId)
    doc.getMap('meta').set('version', 1)
    const item = new Y.Map<unknown>()
    item.set('ton', 12)
    item.set('remark', '旧')
    doc.getMap<Y.Map<unknown>>('items').set(itemId, item)

    handle.server.hocuspocus.documents.set(room, doc as never)
    await handle.quoteMaterializer.syncOnLoad(room, doc)

    doc.transact(() => {
      item.set('ton', 99)
      item.set('remark', '新')
    }, 'client')
    await handle.quoteMaterializer.observe(room, doc, '9001')
    await handle.quoteMaterializer.flushRoom(room)

    assert.equal(store.getQuoteItem(itemId)?.ton, 12)
    assert.equal(store.getQuoteItem(itemId)?.remark, '新')
    assert.equal(item.get('ton'), 12)
    assert.equal(item.get('remark'), '新')
    assert.equal(doc.getMap('meta').get('version'), 2)

    handle.server.hocuspocus.documents.delete(room)
    doc.destroy()
    await handle.stop()
  })
})

describe('优雅退出与断连顺序：先 flushAll 再清 Redis 活跃房间标记', () => {
  it('stop() 必须等待 persistence/materializer/quoteMaterializer flushAll 完成后才清理 Redis active key', async () => {
    const events: string[] = []
    const room = 'supplier-price-list:1001'
    const quoteRoom = 'quote-sheet:380031723435458560'
    const store = new MemoryStore({
      lists: [
        {
          listId: '1001',
          supplierId: '2001',
          brandName: '沙钢',
          quotedOn: '2026-12-25',
          warehouse: '东恒库',
          version: 0,
        },
      ],
      quoteSheets: [{ sheetId: '380031723435458560', version: 0 }],
      quoteItems: [
        {
          itemId: '380031723435458561',
          sheetId: '380031723435458560',
          lineNo: 1,
          ton: 10,
          remark: null,
        },
      ],
    })

    const delay = (ms: number) =>
      new Promise<void>((resolve) => setTimeout(resolve, ms))

    const originalAppend = store.appendUpdates.bind(store)
    store.appendUpdates = async (r, updates) => {
      await delay(15)
      const count = await originalAppend(r, updates)
      events.push(`flush:persistence:${r}`)
      return count
    }
    const originalApply = store.applyChanges.bind(store)
    store.applyChanges = async (req) => {
      await delay(20)
      const res = await originalApply(req)
      events.push(`flush:materializer:${req.room}`)
      return res
    }
    const originalApplyQuote = store.applyQuoteChanges.bind(store)
    store.applyQuoteChanges = async (req) => {
      await delay(25)
      const res = await originalApplyQuote(req)
      events.push(`flush:quoteMaterializer:${req.room}`)
      return res
    }

    const fakeRedis: CollabRedis = {
      publishListChanged: async () => {},
      setRoomActive: async (r) => {
        events.push(`redis:set:${r}`)
      },
      clearRoomActive: async (r) => {
        events.push(`redis:clear:${r}`)
      },
      subscribeStructure: async () => {},
      status: () => 'ready',
      quit: async () => {
        events.push('redis:quit')
      },
    }

    const handle = createCollabServer({
      config: { ...testConfig(), debounceMs: 60_000, maxDebounceMs: 60_000 },
      logger: silentLogger(),
      docStore: store,
      materializeStore: store,
      quoteMaterializeStore: store,
      redis: fakeRedis,
    })

    // 模拟两个活跃房间已通过鉴权写入 Redis active key
    const tokenA = await signRoomToken(room, '9001')
    const tokenB = await signRoomToken(quoteRoom, '9002')
    await handle.server.hocuspocus.configuration.onAuthenticate?.({
      documentName: room,
      token: tokenA,
      requestParameters: new URLSearchParams(),
      connectionConfig: { readOnly: false },
      socketId: 'sock-a',
    } as never)
    await handle.server.hocuspocus.configuration.onAuthenticate?.({
      documentName: quoteRoom,
      token: tokenB,
      requestParameters: new URLSearchParams(),
      connectionConfig: { readOnly: false },
      socketId: 'sock-b',
    } as never)

    // 分别挂起 persistence、materializer 与 quoteMaterializer 待落库任务
    handle.persistence.recordUpdate(room, new Uint8Array([1, 2, 3]))

    const priceDoc = new Y.Doc()
    priceDoc.getMap('meta').set('listId', '1001')
    await handle.materializer.syncOnLoad(room, priceDoc)
    priceDoc.transact(() => {
      const cell = new Y.Map<unknown>()
      cell.set('price', 3300)
      cell.set('priceStatus', 'NORMAL')
      cell.set('remark', '')
      priceDoc
        .getMap<Y.Map<unknown>>('cells')
        .set('盘螺\u0000HRB400\u00008\u00009', cell)
    })
    await handle.materializer.observe(room, priceDoc, '9001')

    const quoteDoc = new Y.Doc()
    quoteDoc.getMap('meta').set('sheetId', '380031723435458560')
    await handle.quoteMaterializer.syncOnLoad(quoteRoom, quoteDoc)
    quoteDoc.transact(() => {
      const item = new Y.Map<unknown>()
      item.set('ton', 22)
      quoteDoc.getMap<Y.Map<unknown>>('items').set('380031723435458561', item)
    })
    await handle.quoteMaterializer.observe(quoteRoom, quoteDoc, '9002')

    await handle.stop()

    const flushIndices = [
      events.indexOf(`flush:persistence:${room}`),
      events.indexOf(`flush:materializer:${room}`),
      events.indexOf(`flush:quoteMaterializer:${quoteRoom}`),
    ]
    const clearIndices = [
      events.indexOf(`redis:clear:${room}`),
      events.indexOf(`redis:clear:${quoteRoom}`),
    ]
    const quitIndex = events.indexOf('redis:quit')

    for (const idx of flushIndices) {
      assert.ok(idx >= 0, `缺少 flush 事件：${JSON.stringify(events)}`)
    }
    for (const idx of clearIndices) {
      assert.ok(idx >= 0, `缺少 redis:clear 事件：${JSON.stringify(events)}`)
    }
    const lastFlush = Math.max(...flushIndices)
    const firstClear = Math.min(...clearIndices)
    assert.ok(
      lastFlush < firstClear,
      `所有 flushAll 必须在 clearRoomActive 之前完成：${JSON.stringify(events)}`,
    )
    assert.ok(
      Math.max(...clearIndices) < quitIndex,
      `clearRoomActive 必须在 redis.quit 之前完成：${JSON.stringify(events)}`,
    )

    priceDoc.destroy()
    quoteDoc.destroy()
  })

  it('onDisconnect 同样先 flushRoom 再清理 Redis 活跃房间标记', async () => {
    const events: string[] = []
    const room = 'supplier-price-list:1001'
    const store = new MemoryStore({
      lists: [
        {
          listId: '1001',
          supplierId: '2001',
          brandName: '沙钢',
          quotedOn: '2026-12-25',
          warehouse: '东恒库',
          version: 0,
        },
      ],
    })
    const originalApply = store.applyChanges.bind(store)
    store.applyChanges = async (req) => {
      await new Promise<void>((resolve) => setTimeout(resolve, 15))
      const res = await originalApply(req)
      events.push(`flush:${req.room}`)
      return res
    }
    const fakeRedis: CollabRedis = {
      publishListChanged: async () => {},
      setRoomActive: async () => {},
      clearRoomActive: async (r) => {
        events.push(`clear:${r}`)
      },
      subscribeStructure: async () => {},
      status: () => 'ready',
      quit: async () => {},
    }

    const handle = createCollabServer({
      config: { ...testConfig(), debounceMs: 60_000, maxDebounceMs: 60_000 },
      logger: silentLogger(),
      docStore: store,
      materializeStore: store,
      quoteMaterializeStore: store,
      redis: fakeRedis,
    })

    const token = await signRoomToken(room, '9001')
    const claims =
      await handle.server.hocuspocus.configuration.onAuthenticate?.({
        documentName: room,
        token,
        requestParameters: new URLSearchParams(),
        connectionConfig: { readOnly: false },
        socketId: 'sock-1',
      } as never)

    const priceDoc = new Y.Doc()
    priceDoc.getMap('meta').set('listId', '1001')
    await handle.materializer.syncOnLoad(room, priceDoc)
    priceDoc.transact(() => {
      const cell = new Y.Map<unknown>()
      cell.set('price', 3400)
      cell.set('priceStatus', 'NORMAL')
      cell.set('remark', '')
      priceDoc
        .getMap<Y.Map<unknown>>('cells')
        .set('盘螺\u0000HRB400\u00008\u00009', cell)
    })
    await handle.materializer.observe(room, priceDoc, '9001')

    await handle.server.hocuspocus.configuration.onDisconnect?.({
      documentName: room,
      context: claims,
      socketId: 'sock-1',
    } as never)

    assert.deepEqual(events, [`flush:${room}`, `clear:${room}`])
    priceDoc.destroy()
    await handle.stop()
  })
})
