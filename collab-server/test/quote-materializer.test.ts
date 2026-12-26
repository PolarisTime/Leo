import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import * as Y from 'yjs'
import { SERVER_SYNC_ORIGIN } from '../src/materializer-support.js'
import {
  type QuoteLockedTonRejectedEvent,
  QuoteMaterializer,
} from '../src/quote-materializer.js'
import { MemoryStore } from '../src/store/memory-store.js'
import { silentLogger } from './support.js'

const SHEET_ID = '380031723435458560'
const ROOM = `quote-sheet:${SHEET_ID}`
const ITEM_A = '380031723435458561'
const ITEM_B = '380031723435458562'
const ITEM_C = '380031723435458563'

function seedStore(): MemoryStore {
  return new MemoryStore({
    quoteSheets: [{ sheetId: SHEET_ID, version: 0 }],
    quoteItems: [
      {
        itemId: ITEM_A,
        sheetId: SHEET_ID,
        lineNo: 1,
        ton: 10,
        remark: '原备注',
      },
      { itemId: ITEM_B, sheetId: SHEET_ID, lineNo: 2, ton: null, remark: null },
    ],
  })
}

function makeDoc(): Y.Doc {
  const doc = new Y.Doc()
  doc.getMap('meta').set('sheetId', SHEET_ID)
  doc.getMap('meta').set('version', 0)
  return doc
}

function itemMap(doc: Y.Doc, itemId: string): Y.Map<unknown> {
  const items = doc.getMap<Y.Map<unknown>>('items')
  let item = items.get(itemId)
  if (!item) {
    item = new Y.Map<unknown>()
    items.set(itemId, item)
  }
  return item
}

function createMaterializer(
  store: MemoryStore,
  extra: Partial<ConstructorParameters<typeof QuoteMaterializer>[0]> = {},
): QuoteMaterializer {
  return new QuoteMaterializer({
    store,
    logger: silentLogger(),
    debounceMs: 5,
    maxDebounceMs: 20,
    retryBaseMs: 10_000,
    retryMaxMs: 20_000,
    ...extra,
  })
}

describe('报单比价物化器：ton/remark 差异写', () => {
  it('改吨位与备注 → 更新明细行 + 报价单版本 +1', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    doc.transact(() => {
      itemMap(doc, ITEM_A).set('ton', 12.5)
      itemMap(doc, ITEM_A).set('remark', '急单')
    })
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.deepEqual(result, { version: '1', updated: 1 })
    const row = store.getQuoteItem(ITEM_A)
    assert.equal(row?.ton, 12.5)
    assert.equal(row?.remark, '急单')
    assert.equal(store.quoteSheets.get(SHEET_ID)?.version, 1)
    // 未变化的行不写、也不加版本
    assert.equal(store.getQuoteItem(ITEM_B)?.ton, null)
    materializer.dispose()
  })

  it('重复物化幂等：无变更 → 不写库、不加版本', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)
    doc.transact(() => itemMap(doc, ITEM_A).set('ton', 12.5))
    await materializer.observe(ROOM, doc, '9001')
    await materializer.flushRoom(ROOM)

    const applyCalls = store.quoteApplyCalls
    await materializer.observe(ROOM, doc, '9001')
    const second = await materializer.flushRoom(ROOM)

    assert.equal(second, null)
    assert.equal(store.quoteApplyCalls, applyCalls)
    assert.equal(store.quoteSheets.get(SHEET_ID)?.version, 1)
    materializer.dispose()
  })

  it('清空字段（删键）= 写 SQL NULL（不是"忽略"）', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    // 先播种：文档里已有 ITEM_A 的 ton=10 / remark=原备注
    doc.transact(() => {
      itemMap(doc, ITEM_A).set('ton', 10)
      itemMap(doc, ITEM_A).set('remark', '原备注')
    })
    await materializer.syncOnLoad(ROOM, doc)

    doc.transact(() => {
      itemMap(doc, ITEM_A).delete('ton')
      itemMap(doc, ITEM_A).delete('remark')
    })
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result?.updated, 1)
    const row = store.getQuoteItem(ITEM_A)
    assert.equal(row?.ton, null)
    assert.equal(row?.remark, null)
    materializer.dispose()
  })

  it('文档里整行消失 → 不删明细行、保留 SQL 原值（结构归 REST）', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    doc.transact(() => itemMap(doc, ITEM_A).set('ton', 10))
    await materializer.syncOnLoad(ROOM, doc)

    doc.transact(() => {
      doc.getMap<Y.Map<unknown>>('items').delete(ITEM_A)
    })
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result, null)
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 10)
    assert.equal(store.quoteSheets.get(SHEET_ID)?.version, 0)
    materializer.dispose()
  })

  it('SQL 里不存在的 itemId → 忽略（不插行、不顶版本）', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    doc.transact(() => {
      itemMap(doc, '380031723435459999').set('ton', 99)
    })
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result, null)
    assert.equal(store.getQuoteItem('380031723435459999'), undefined)
    assert.equal(store.quoteSheets.get(SHEET_ID)?.version, 0)
    assert.equal(materializer.metrics().ignoredItems, 1)
    materializer.dispose()
  })

  it('净变化为零（改回原值）不写库、不加版本', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    doc.transact(() => itemMap(doc, ITEM_A).set('ton', 10))
    await materializer.syncOnLoad(ROOM, doc)

    doc.transact(() => itemMap(doc, ITEM_A).set('ton', 20))
    await materializer.observe(ROOM, doc, '9001')
    doc.transact(() => itemMap(doc, ITEM_A).set('ton', 10))
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result, null)
    assert.equal(store.quoteSheets.get(SHEET_ID)?.version, 0)
    materializer.dispose()
  })

  it('失败时保留 dirty，重试成功后数据不丢', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)
    doc.transact(() => itemMap(doc, ITEM_A).set('ton', 12.5))
    await materializer.observe(ROOM, doc, '9001')

    store.failNextApply = new Error('db down')
    await assert.rejects(materializer.flushRoom(ROOM))
    assert.equal(materializer.metrics().pendingItems, 1)
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 10)

    const result = await materializer.flushRoom(ROOM)
    assert.equal(result?.updated, 1)
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 12.5)
    materializer.dispose()
  })

  it('加载期对账：SQL 与文档不一致 → 自动补齐（崩溃恢复）', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    doc.transact(() => itemMap(doc, ITEM_A).set('ton', 8))

    await materializer.syncOnLoad(ROOM, doc)
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result?.updated, 1)
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 8)
    materializer.dispose()
  })

  it('缺少 meta.sheetId 时用房间前缀的 sheetId 兜底', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = new Y.Doc() // 不带 meta
    doc.transact(() => itemMap(doc, ITEM_A).set('ton', 7))

    await materializer.syncOnLoad(ROOM, doc)
    const result = await materializer.flushRoom(ROOM)

    assert.equal(materializer.sheetIdOf(ROOM), SHEET_ID)
    assert.equal(result?.updated, 1)
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 7)
    materializer.dispose()
  })
})

describe('报单比价物化器：reloadBaseline 双向同步与锁校验', () => {
  it('REST 改 ton 后 reloadBaseline 用 SERVER_SYNC_ORIGIN 回写 Y.Doc，后续改 remark 不覆写 REST 吨位', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    doc.transact(() => {
      itemMap(doc, ITEM_A).set('ton', 10)
      itemMap(doc, ITEM_A).set('remark', '原备注')
    })
    await materializer.syncOnLoad(ROOM, doc)

    const origins: unknown[] = []
    doc.on('update', (_update: Uint8Array, origin: unknown) => {
      origins.push(origin)
    })

    // 模拟外部 Java REST 将 ITEM_A.ton 从 10 改为 25
    const rowA = store.quoteItems.get(ITEM_A)
    assert.ok(rowA)
    rowA.ton = 25

    await materializer.reloadBaseline(ROOM, doc)

    // Y.Doc 已使用非用户 origin 同步为最新 ton=25，且未反向写回 SQL
    assert.equal(itemMap(doc, ITEM_A).get('ton'), 25)
    assert.equal(itemMap(doc, ITEM_A).get('remark'), '原备注')
    assert.deepEqual(origins, [SERVER_SYNC_ORIGIN])
    assert.equal(store.quoteApplyCalls, 0)
    assert.equal(materializer.metrics().pendingItems, 0)

    // 接下来协作用户只修改 remark：ton 应保持 REST 的 25，绝不被旧值 10 覆写
    doc.transact(() => {
      itemMap(doc, ITEM_A).set('remark', '协作新备注')
    }, 'user-edit')
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.deepEqual(result, { version: '1', updated: 1 })
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 25)
    assert.equal(store.getQuoteItem(ITEM_A)?.remark, '协作新备注')
    materializer.dispose()
  })

  it('REST 清空 ton / 新增行 / 删除行 → reloadBaseline 同步清理并写入 Y.Doc', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    doc.transact(() => {
      itemMap(doc, ITEM_A).set('ton', 10)
      itemMap(doc, ITEM_A).set('remark', '原备注')
      itemMap(doc, ITEM_B).set('ton', 5)
    })
    await materializer.syncOnLoad(ROOM, doc)
    await materializer.flushRoom(ROOM)

    // REST：清空 ITEM_A.ton、删除 ITEM_B、新增 ITEM_C
    const rowA = store.quoteItems.get(ITEM_A)
    assert.ok(rowA)
    rowA.ton = null
    store.quoteItems.delete(ITEM_B)
    store.quoteItems.set(ITEM_C, {
      itemId: ITEM_C,
      sheetId: SHEET_ID,
      lineNo: 3,
      ton: 30,
      remark: 'REST新行',
    })

    await materializer.reloadBaseline(ROOM, doc)

    const items = doc.getMap<Y.Map<unknown>>('items')
    assert.equal(items.get(ITEM_A)?.get('ton'), undefined)
    assert.equal(items.get(ITEM_A)?.get('remark'), '原备注')
    assert.equal(items.has(ITEM_B), false)
    assert.equal(items.get(ITEM_C)?.get('ton'), 30)
    assert.equal(items.get(ITEM_C)?.get('remark'), 'REST新行')

    // 后续编辑 ITEM_A.remark 仍保持 ton=null
    doc.transact(() => itemMap(doc, ITEM_A).set('remark', '改备注'))
    await materializer.observe(ROOM, doc, '9001')
    await materializer.flushRoom(ROOM)
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, null)
    assert.equal(store.getQuoteItem(ITEM_A)?.remark, '改备注')
    materializer.dispose()
  })

  it('协作待刷盘 remark 与 REST 并发改 ton：reloadBaseline 按字段合并，两者都不丢', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    doc.transact(() => {
      itemMap(doc, ITEM_A).set('ton', 10)
      itemMap(doc, ITEM_A).set('remark', '原备注')
    })
    await materializer.syncOnLoad(ROOM, doc)

    // 协作用户先改了 remark（尚未 flush）
    doc.transact(() => itemMap(doc, ITEM_A).set('remark', '未落盘备注'))
    await materializer.observe(ROOM, doc, '9001')
    assert.equal(materializer.metrics().pendingItems, 1)

    // 此时 REST 改了 ton=40
    const rowA = store.quoteItems.get(ITEM_A)
    assert.ok(rowA)
    rowA.ton = 40
    await materializer.reloadBaseline(ROOM, doc)

    assert.equal(itemMap(doc, ITEM_A).get('ton'), 40)
    assert.equal(itemMap(doc, ITEM_A).get('remark'), '未落盘备注')

    await materializer.flushRoom(ROOM)
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 40)
    assert.equal(store.getQuoteItem(ITEM_A)?.remark, '未落盘备注')
    materializer.dispose()
  })

  it('单据 specQuantityLocked=true 时：跳过 ton 写入、放行 remark，并触发 onLockedTonRejected', async () => {
    const store = new MemoryStore({
      quoteSheets: [
        { sheetId: SHEET_ID, version: 2, specQuantityLocked: true },
      ],
      quoteItems: [
        {
          itemId: ITEM_A,
          sheetId: SHEET_ID,
          lineNo: 1,
          ton: 10,
          remark: '原备注',
        },
      ],
    })
    const rejected: QuoteLockedTonRejectedEvent[] = []
    const materializedVersions: string[] = []
    const materializer = createMaterializer(store, {
      onLockedTonRejected: (event) => {
        rejected.push(event)
      },
      onMaterialized: (event) => {
        materializedVersions.push(event.version)
      },
    })
    const doc = makeDoc()
    doc.transact(() => {
      itemMap(doc, ITEM_A).set('ton', 10)
      itemMap(doc, ITEM_A).set('remark', '原备注')
    })
    await materializer.syncOnLoad(ROOM, doc)

    // 仅改 ton：被锁拦截，版本不自增，也不触发 onMaterialized
    doc.transact(() => itemMap(doc, ITEM_A).set('ton', 99))
    await materializer.observe(ROOM, doc, '9001')
    const tonOnly = await materializer.flushRoom(ROOM)
    assert.equal(tonOnly?.updated, 0)
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 10)
    assert.equal(store.quoteSheets.get(SHEET_ID)?.version, 2)
    assert.equal(materializedVersions.length, 0)
    assert.equal(rejected.length, 1)
    assert.equal(rejected[0]?.revertedTons.get(ITEM_A), 10)

    // 同时改 ton 与 remark：ton 仍保持 10，remark 落库且版本 +1
    doc.transact(() => {
      itemMap(doc, ITEM_A).set('ton', 88)
      itemMap(doc, ITEM_A).set('remark', '锁定期间允许改备注')
    })
    await materializer.observe(ROOM, doc, '9001')
    const mixed = await materializer.flushRoom(ROOM)
    assert.equal(mixed?.updated, 1)
    assert.equal(mixed?.version, '3')
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 10)
    assert.equal(store.getQuoteItem(ITEM_A)?.remark, '锁定期间允许改备注')
    assert.deepEqual(materializedVersions, ['3'])
    materializer.dispose()
  })

  it('行级 locked=true 时：仅跳过该行 ton，允许该行 remark 与其他未锁行 ton', async () => {
    const store = new MemoryStore({
      quoteSheets: [{ sheetId: SHEET_ID, version: 0 }],
      quoteItems: [
        {
          itemId: ITEM_A,
          sheetId: SHEET_ID,
          lineNo: 1,
          ton: 10,
          remark: '原A',
          locked: true,
        },
        {
          itemId: ITEM_B,
          sheetId: SHEET_ID,
          lineNo: 2,
          ton: 5,
          remark: null,
          locked: false,
        },
      ],
    })
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    doc.transact(() => {
      itemMap(doc, ITEM_A).set('ton', 10)
      itemMap(doc, ITEM_A).set('remark', '原A')
      itemMap(doc, ITEM_B).set('ton', 5)
    })
    await materializer.syncOnLoad(ROOM, doc)

    doc.transact(() => {
      itemMap(doc, ITEM_A).set('ton', 99)
      itemMap(doc, ITEM_A).set('remark', '新A')
      itemMap(doc, ITEM_B).set('ton', 15)
    })
    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result?.updated, 2)
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 10)
    assert.equal(store.getQuoteItem(ITEM_A)?.remark, '新A')
    assert.equal(store.getQuoteItem(ITEM_B)?.ton, 15)
    materializer.dispose()
  })

  it('已开吨位 openedTon 正常物化、清空归 NULL，且在规格数量锁与行锁下均放行', async () => {
    const store = new MemoryStore({
      quoteSheets: [
        { sheetId: SHEET_ID, version: 1, specQuantityLocked: true },
      ],
      quoteItems: [
        {
          itemId: ITEM_A,
          sheetId: SHEET_ID,
          lineNo: 1,
          ton: 50,
          openedTon: null,
          remark: null,
          locked: true,
        },
      ],
    })
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    doc.transact(() => {
      itemMap(doc, ITEM_A).set('ton', 50)
    })
    await materializer.syncOnLoad(ROOM, doc)

    doc.transact(() => {
      itemMap(doc, ITEM_A).set('openedTon', 20.5)
    })
    await materializer.observe(ROOM, doc, '9001')
    const setRes = await materializer.flushRoom(ROOM)
    assert.equal(setRes?.updated, 1)
    assert.equal(store.getQuoteItem(ITEM_A)?.openedTon, 20.5)

    doc.transact(() => {
      itemMap(doc, ITEM_A).delete('openedTon')
    })
    await materializer.observe(ROOM, doc, '9001')
    const clearRes = await materializer.flushRoom(ROOM)
    assert.equal(clearRes?.updated, 1)
    assert.equal(store.getQuoteItem(ITEM_A)?.openedTon, null)
    materializer.dispose()
  })

  it('未播种行单字段编辑（只写 openedTon）：不得抹掉同行 ton/remark，且补齐回 Y.Doc', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    // 故意跳过 syncOnLoad 播种，模拟房间内尚未播种 ITEM_A 时直接只改 openedTon
    doc.transact(() => {
      itemMap(doc, ITEM_A).set('openedTon', 4.5)
    }, 'user-edit')

    await materializer.observe(ROOM, doc, '9001')
    const result = await materializer.flushRoom(ROOM)

    assert.equal(result?.updated, 1)
    // SQL 保留 ton=10 与 remark='原备注'，仅更新 openedTon=4.5
    assert.equal(store.getQuoteItem(ITEM_A)?.ton, 10)
    assert.equal(store.getQuoteItem(ITEM_A)?.openedTon, 4.5)
    assert.equal(store.getQuoteItem(ITEM_A)?.remark, '原备注')
    // Y.Doc 同步补齐兄弟字段，前端回读不会将 ton/remark 覆盖为 undefined
    assert.equal(itemMap(doc, ITEM_A).get('ton'), 10)
    assert.equal(itemMap(doc, ITEM_A).get('openedTon'), 4.5)
    assert.equal(itemMap(doc, ITEM_A).get('remark'), '原备注')
    materializer.dispose()
  })

  it('REST 新增行前客户端抢先只写单字段：reloadBaseline 补齐兄弟字段且保留客户端编辑', async () => {
    const store = seedStore()
    const materializer = createMaterializer(store)
    const doc = makeDoc()
    await materializer.syncOnLoad(ROOM, doc)

    // REST 新增 ITEM_C(ton=30, remark='REST备注')
    store.quoteItems.set(ITEM_C, {
      itemId: ITEM_C,
      sheetId: SHEET_ID,
      lineNo: 3,
      ton: 30,
      openedTon: null,
      remark: 'REST备注',
    })
    // 通知到达前客户端先在 Y.Doc 为 ITEM_C 只写了 openedTon=6
    doc.transact(() => {
      itemMap(doc, ITEM_C).set('openedTon', 6)
    }, 'user-edit')

    await materializer.reloadBaseline(ROOM, doc)

    assert.equal(itemMap(doc, ITEM_C).get('ton'), 30)
    assert.equal(itemMap(doc, ITEM_C).get('openedTon'), 6)
    assert.equal(itemMap(doc, ITEM_C).get('remark'), 'REST备注')
    await materializer.flushRoom(ROOM)
    assert.equal(store.getQuoteItem(ITEM_C)?.ton, 30)
    assert.equal(store.getQuoteItem(ITEM_C)?.openedTon, 6)
    assert.equal(store.getQuoteItem(ITEM_C)?.remark, 'REST备注')
    materializer.dispose()
  })
})
