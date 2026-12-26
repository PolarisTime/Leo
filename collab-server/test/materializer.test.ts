import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import * as Y from 'yjs'
import { type CellValue, makeCellKey } from '../src/doc-model.js'
import { CollabMaterializer } from '../src/materializer.js'
import { MemoryStore } from '../src/store/memory-store.js'
import { silentLogger } from './support.js'

const ROOM = 'supplier-price-list:1001'
const LIST_ID = '1001'

const CELL = { category: '盘螺', material: 'HRB400', spec: 8, length: '9' }
const CELL_KEY = makeCellKey(CELL)
const OTHER_CELL = {
  category: '螺纹钢',
  material: 'HRB400E',
  spec: 12,
  length: '',
}

function seedStore(): MemoryStore {
  return new MemoryStore({
    lists: [
      {
        listId: LIST_ID,
        supplierId: '2001',
        brandName: '沙钢',
        quotedOn: '2026-11-13',
        warehouse: '东恒库',
        version: 0,
      },
    ],
    items: [],
  })
}

function makeDoc(): Y.Doc {
  const doc = new Y.Doc()
  doc.getMap('meta').set('listId', LIST_ID)
  return doc
}

function setCell(
  doc: Y.Doc,
  parts: { category: string; material: string; spec: number; length: string },
  value: CellValue,
): void {
  doc.transact(() => {
    const cells = doc.getMap<Y.Map<unknown>>('cells')
    const cell = new Y.Map<unknown>()
    cell.set('price', value.price)
    // 与前端 collab-doc.ts 同一字段名（权威名是 priceStatus）
    cell.set('priceStatus', value.status)
    cell.set('remark', value.remark)
    cells.set(makeCellKey(parts), cell)
  })
}

function createMaterializer(store: MemoryStore): CollabMaterializer {
  return new CollabMaterializer({
    store,
    logger: silentLogger(),
    debounceMs: 5,
    maxDebounceMs: 20,
    retryBaseMs: 10_000,
    retryMaxMs: 20_000,
  })
}

describe('物化器：差异写与幂等', () => {
  it('新增格 → upsert 条目 + 版本 +1 + 一条审计（带回 actor）', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    setCell(doc, CELL, { price: 3280, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.ok(result)
    assert.equal(result.version, '1')
    assert.equal(result.upserted, 1)
    assert.equal(result.audited, 1)
    const item = store.getItem(LIST_ID, CELL_KEY)
    assert.ok(item)
    assert.equal(item.price, 3280)
    assert.equal(item.spec, 8)
    assert.equal(store.audits.length, 1)
    assert.equal(store.audits[0]?.actorId, '9001')
    assert.equal(store.audits[0]?.listRevision, '1')
    // 审计存的是 DB 形态（NUL → US），否则真实库会因 0x00 直接整流回滚。
    assert.ok(store.audits[0]?.cellKey.includes('\u001f'))
    assert.ok(!store.audits[0]?.cellKey.includes('\u0000'))
    materializer.dispose()
  })

  it('文档没变化时重复 store 不写库、不加版本（幂等）', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)
    setCell(doc, CELL, { price: 3280, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9001')
    await materializer.flushRoom(ROOM)

    const applyCalls = store.applyCalls
    const version = store.lists.get(LIST_ID)?.version

    await materializer.observe(ROOM, doc, '9001')
    const second = await materializer.flushRoom(ROOM)

    assert.equal(second, null)
    assert.equal(store.applyCalls, applyCalls)
    assert.equal(store.lists.get(LIST_ID)?.version, version)
    assert.equal(store.audits.length, 1)
    materializer.dispose()
  })

  it('改价 → 同一条目更新（不新增行）+ 版本再 +1', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)
    setCell(doc, CELL, { price: 3280, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9001')
    await materializer.flushRoom(ROOM)
    const originalId = store.getItem(LIST_ID, CELL_KEY)?.id

    setCell(doc, CELL, { price: 3300, status: 'NORMAL', remark: '调价' })
    await materializer.observe(ROOM, doc, '9002')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result?.version, '2')
    const item = store.getItem(LIST_ID, CELL_KEY)
    assert.equal(item?.id, originalId)
    assert.equal(item?.price, 3300)
    assert.equal(item?.remark, '调价')
    assert.equal(store.items.size, 1)
    materializer.dispose()
  })

  it('清空格（价格空 + NORMAL + 无备注）→ 删除条目并留审计', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)
    setCell(doc, CELL, { price: 3280, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9001')
    await materializer.flushRoom(ROOM)
    assert.ok(store.getItem(LIST_ID, CELL_KEY))

    setCell(doc, CELL, { price: null, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result?.deleted, 1)
    assert.equal(store.getItem(LIST_ID, CELL_KEY), undefined)
    assert.equal(store.audits.length, 2)
    materializer.dispose()
  })

  it('有价格且标记缺货（OUT_OF_STOCK）保留原价落库', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    setCell(doc, CELL, { price: 3280, status: 'OUT_OF_STOCK', remark: '' })
    await materializer.observe(ROOM, doc, '9001')
    await materializer.flushRoom(ROOM)

    const item = store.getItem(LIST_ID, CELL_KEY)
    assert.equal(item?.price, 3280)
    assert.equal(item?.status, 'OUT_OF_STOCK')
    materializer.dispose()
  })

  it('空格标记无货（price=null + OUT_OF_STOCK）落库 price=null + OUT_OF_STOCK，取消无货后删除行', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    setCell(doc, CELL, { price: null, status: 'OUT_OF_STOCK', remark: '缺货' })
    await materializer.observe(ROOM, doc, '9001')
    const marked = await materializer.flushRoom(ROOM)

    assert.equal(marked?.upserted, 1)
    assert.equal(marked?.deleted, 0)
    const item = store.getItem(LIST_ID, CELL_KEY)
    assert.ok(item)
    assert.equal(item.price, null)
    assert.equal(item.status, 'OUT_OF_STOCK')
    assert.equal(item.remark, '缺货')
    assert.equal(store.lists.get(LIST_ID)?.version, 1)

    // 取消无货（回到 NORMAL 且无价）→ 删除 SQL 行
    setCell(doc, CELL, { price: null, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9002')
    const cleared = await materializer.flushRoom(ROOM)
    assert.equal(cleared?.deleted, 1)
    assert.equal(store.getItem(LIST_ID, CELL_KEY), undefined)
    materializer.dispose()
  })

  it('无价格且非 OUT_OF_STOCK（如仅带备注或 PENDING）不落成幽灵行，并清理 Y.Doc 残留备注', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    setCell(doc, CELL, { price: null, status: 'PENDING', remark: '幽灵备注' })
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result, null)
    assert.equal(store.getItem(LIST_ID, CELL_KEY), undefined)
    assert.equal(store.lists.get(LIST_ID)?.version, 0)
    // Y.Doc 残留的备注与状态已被清理，后续重新填价不会复活旧备注
    const rawCell = doc.getMap<Y.Map<unknown>>('cells').get(CELL_KEY)
    assert.equal(rawCell?.get('remark'), '')
    assert.equal(rawCell?.get('priceStatus'), 'NORMAL')
    materializer.dispose()
  })

  it('清空既有格价格时即使前端未清 remark 也会清理 Y.Doc 残留，重填价格不复活旧备注', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    setCell(doc, CELL, { price: 3280, status: 'NORMAL', remark: '历史备注' })
    await materializer.observe(ROOM, doc, '9001')
    await materializer.flushRoom(ROOM)
    assert.equal(store.getItem(LIST_ID, CELL_KEY)?.remark, '历史备注')

    // 模拟只把 price 设为 null、遗留 remark='历史备注'
    doc.transact(() => {
      doc.getMap<Y.Map<unknown>>('cells').get(CELL_KEY)?.set('price', null)
    })
    await materializer.observe(ROOM, doc, '9002')
    const cleared = await materializer.flushRoom(ROOM)
    assert.equal(cleared?.deleted, 1)
    assert.equal(store.getItem(LIST_ID, CELL_KEY), undefined)

    // 重填新价格：不得复活 '历史备注'
    doc.transact(() => {
      doc.getMap<Y.Map<unknown>>('cells').get(CELL_KEY)?.set('price', 3350)
    })
    await materializer.observe(ROOM, doc, '9003')
    await materializer.flushRoom(ROOM)
    assert.equal(store.getItem(LIST_ID, CELL_KEY)?.price, 3350)
    assert.equal(store.getItem(LIST_ID, CELL_KEY)?.remark, '')
    assert.equal(store.audits.at(-1)?.remark, null)
    materializer.dispose()
  })

  it('有价格清空 remark（写空串或删键）落库清空且审计记 null', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    setCell(doc, CELL, { price: 3280, status: 'NORMAL', remark: '原备注' })
    await materializer.observe(ROOM, doc, '9001')
    await materializer.flushRoom(ROOM)

    doc.transact(() => {
      doc.getMap<Y.Map<unknown>>('cells').get(CELL_KEY)?.delete('remark')
    })
    await materializer.observe(ROOM, doc, '9002')
    const updated = await materializer.flushRoom(ROOM)

    assert.equal(updated?.upserted, 1)
    assert.equal(store.getItem(LIST_ID, CELL_KEY)?.remark, '')
    assert.equal(store.audits.at(-1)?.remark, null)
    materializer.dispose()
  })

  it('失败时保留 dirty，重试成功后数据不丢', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)
    setCell(doc, CELL, { price: 3280, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9001')

    store.failNextApply = new Error('db down')
    await assert.rejects(materializer.flushRoom(ROOM))
    assert.equal(materializer.metrics().pendingCells, 1)
    assert.equal(store.getItem(LIST_ID, CELL_KEY), undefined)

    const result = await materializer.flushRoom(ROOM)
    assert.equal(result?.upserted, 1)
    assert.equal(store.getItem(LIST_ID, CELL_KEY)?.price, 3280)
    assert.equal(materializer.metrics().pendingCells, 0)
    materializer.dispose()
  })

  it('按格归因：两个用户分别改两格，审计各记各的 actor', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    setCell(doc, CELL, { price: 3280, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9001')
    setCell(doc, OTHER_CELL, { price: 3500, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9002')
    await materializer.flushRoom(ROOM)

    const actors = store.audits.map((row) => row.actorId).sort()
    assert.deepEqual(actors, ['9001', '9002'])
    materializer.dispose()
  })

  it('清空一个从未落库的格子：不写库、不加版本、不留审计（净变化为零）', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    // 先填后清（debounce 窗口内净变化为零）
    setCell(doc, CELL, { price: 3280, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9001')
    setCell(doc, CELL, { price: null, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result, null)
    assert.equal(store.lists.get(LIST_ID)?.version, 0)
    assert.equal(store.audits.length, 0)
    assert.equal(store.items.size, 0)
    materializer.dispose()
  })

  it('加载时就存在的「空格子」不会被当成变更（每次加载都不该顶版本号）', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    // 文档里有一个空态格子（例如前端清空后写回的占位），SQL 里并没有对应行
    setCell(doc, CELL, { price: null, status: 'NORMAL', remark: '' })

    await materializer.syncOnLoad(ROOM, doc)
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result, null)
    assert.equal(store.lists.get(LIST_ID)?.version, 0)
    assert.equal(materializer.metrics().pendingCells, 0)
    materializer.dispose()
  })

  it('报价日期变化写入表头（quoted_on）', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    doc.getMap('meta').set('quotedOn', '2026-11-14')
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result?.version, '1')
    assert.equal(store.lists.get(LIST_ID)?.quotedOn, '2026-11-14')
    materializer.dispose()
  })

  it('加载时对账：SQL 与文档不一致 → 自动补齐（崩溃恢复）', async () => {
    const store = seedStore()
    // SQL 里已有 3280，但文档（例如崩溃前已同步到别的实例）是 3400。
    store.items.set(`1001\u0001${CELL_KEY}`, {
      listId: LIST_ID,
      id: '9001',
      category: CELL.category,
      material: CELL.material,
      spec: CELL.spec,
      length: CELL.length,
      price: 3280,
      status: 'NORMAL',
      remark: '',
      sortOrder: 1,
    })
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    setCell(doc, CELL, { price: 3400, status: 'NORMAL', remark: '' })

    await materializer.syncOnLoad(ROOM, doc)
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result?.upserted, 1)
    assert.equal(store.getItem(LIST_ID, CELL_KEY)?.price, 3400)
    materializer.dispose()
  })

  it('缺少 listId 时暂缓物化且不丢改动', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = new Y.Doc()
    await materializer.syncOnLoad(ROOM, doc)
    setCell(doc, CELL, { price: 3280, status: 'NORMAL', remark: '' })
    await materializer.observe(ROOM, doc, '9001')
    // ROOM 能解析出 listId=1001，改动留在 pending 里等 flush。
    assert.equal(materializer.metrics().pendingCells, 1)
    assert.equal(materializer.listIdOf(ROOM), LIST_ID)
    // 无法解析 listId 的房间不会凭空写库（flush 时暂缓并重试）。
    await materializer.observe('unknown-room', new Y.Doc(), '9001')
    assert.equal(materializer.listIdOf('unknown-room'), null)
    materializer.dispose()
  })
})
