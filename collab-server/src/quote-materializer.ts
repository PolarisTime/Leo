/**
 * 报单比价（报价单）物化器：Y.Doc → `mk_quote_item.ton/remark` + `mk_quote_sheet.version`。
 *
 * <p>与供应商价格表物化器（`materializer.ts`）**语义一致、形状不同**：</p>
 * <ul>
 *   <li>差异写：只更新「与 SQL 当前值不同」的行；没变化时不写库、不加版本号；</li>
 *   <li>幂等：基于状态差异而不是操作日志，重放同一条 update / 重启重新物化都不产生重复写入；</li>
 *   <li>失败退避：事务失败时 pending 不清空（dirty 永不清），指数退避重试，期间改动合并；</li>
 *   <li>**只更新**：`mk_quote_item` 的行结构（增删行/规格/排序）归 Java REST，CRDT 不插入、不删除。</li>
 * </ul>
 *
 * <p>删除语义（见 `quote-sheet-model.ts`）：格内删字段 = 清空该列（写 NULL）；
 * 整个 `itemId` 从文档消失 = 忽略（保留 SQL 原值），不删明细行。</p>
 *
 * <p>本期**不写审计表**：`mk_supplier_price_cell_op` 的列（list_id/cell_key）不适用；
 * 报价单审计表列为 follow-up（README §12）。</p>
 */

import type * as Y from 'yjs'
import type { Logger } from './logger.js'
import {
  nextRetryDelayMs,
  SERVER_SYNC_ORIGIN,
  SYSTEM_ACTOR_ID,
} from './materializer-support.js'
import {
  applyQuoteSheetDocPatch,
  type QuoteSheetItemRecord,
  type QuoteSheetItemValue,
  quoteItemRecordsEqual,
  readQuoteSheetSnapshot,
  toQuoteItemRecord,
} from './quote-sheet-model.js'
import { parseRoom } from './room.js'
import type {
  QuoteMaterializeResult,
  QuoteMaterializeStore,
} from './store/types.js'

export interface QuoteMaterializedEvent {
  room: string
  sheetId: string
  version: string
  updated: number
  /** 从第一次改动到落库的延迟（毫秒）。 */
  lagMs: number
}

export interface QuoteLockedTonRejectedEvent {
  room: string
  sheetId: string
  /** itemId → SQL 中受锁保护的真实 ton 值（供写回 Y.Doc）。 */
  revertedTons: ReadonlyMap<string, number | null>
}

export interface QuoteMaterializerOptions {
  store: QuoteMaterializeStore
  logger: Logger
  /** debounce 窗口（默认 500ms，与供应商侧一致）。 */
  debounceMs: number
  /** debounce 上限：高频编辑时至少这么久物化一次。 */
  maxDebounceMs?: number
  retryBaseMs?: number
  retryMaxMs?: number
  /** 物化成功后的钩子（同步 DB 版本号回 Y.Doc / Redis 广播 / 指标）。 */
  onMaterialized?: (event: QuoteMaterializedEvent) => void | Promise<void>
  /** 遇到单据/行锁定跳过 ton 写入后的钩子（把权威 ton 回写进 Y.Doc）。 */
  onLockedTonRejected?: (
    event: QuoteLockedTonRejectedEvent,
  ) => void | Promise<void>
  /** 注入定时器（测试用）。 */
  timers?: Pick<typeof globalThis, 'setTimeout' | 'clearTimeout'>
  now?: () => number
  /**
   * 发现未知 itemId 时自动重刷 SQL 基线的最短冷却间隔（毫秒，默认 500）。
   * 防止客户端反复写入不存在的脏 ID 触发高频查库，同时保证无 Redis 部署下
   * REST 新增行后紧接着的协作编辑不会因旧基线被静默丢弃。
   */
  unknownItemReloadCooldownMs?: number
}

interface PendingQuoteChange {
  value: QuoteSheetItemRecord
  actorId: string
}

interface QuoteRoomState {
  room: string
  sheetId: string | null
  /** SQL 已物化的值（diff 基线）。 */
  baseline: Map<string, QuoteSheetItemRecord>
  /** 上一次观察到的文档值。 */
  lastSeen: Map<string, QuoteSheetItemRecord>
  /** 上一次观察时文档里**真实存在**的字段（区分「用户清空」与「文档从未写过」）。 */
  seenFields: Map<string, { ton: boolean; openedTon: boolean; remark: boolean }>
  pending: Map<string, PendingQuoteChange>
  timer: ReturnType<typeof setTimeout> | null
  retryDelayMs: number
  flushChain: Promise<void>
  baselineLoaded: boolean
  lastBaselineReloadAt: number
  pendingSince: number | null
  lastError: string | null
  lastVersion: string | null
}

export interface QuoteMaterializerMetrics {
  rooms: number
  pendingRooms: number
  pendingItems: number
  retryingRooms: number
  /** 文档里有、SQL 里没有（或非 PRODUCT 行）而被忽略的行数累计。 */
  ignoredItems: number
  lastError: string | null
}

/** `load` 阶段：文档缺的字段沿用 SQL 基线值（"无意见"，不是清空）。 */
function mergeWithBaseline(
  baseline: QuoteSheetItemRecord | undefined,
  value: QuoteSheetItemValue | undefined,
): QuoteSheetItemRecord {
  const document = toQuoteItemRecord(value)
  if (!baseline) return document
  return {
    ton: value?.ton === undefined ? baseline.ton : document.ton,
    openedTon:
      value?.openedTon === undefined ? baseline.openedTon : document.openedTon,
    remark: value?.remark === undefined ? baseline.remark : document.remark,
  }
}

export class QuoteMaterializer {
  private readonly store: QuoteMaterializeStore
  private readonly logger: Logger
  private readonly debounceMs: number
  private readonly maxDebounceMs: number
  private readonly retryBaseMs: number
  private readonly retryMaxMs: number
  private readonly onMaterialized?: (
    event: QuoteMaterializedEvent,
  ) => void | Promise<void>
  private readonly onLockedTonRejected?: (
    event: QuoteLockedTonRejectedEvent,
  ) => void | Promise<void>
  private readonly timers: Pick<
    typeof globalThis,
    'setTimeout' | 'clearTimeout'
  >
  private readonly now: () => number
  private readonly unknownItemReloadCooldownMs: number
  private readonly rooms = new Map<string, QuoteRoomState>()
  private lastError: string | null = null
  private ignoredItems = 0

  constructor(options: QuoteMaterializerOptions) {
    this.store = options.store
    this.logger = options.logger
    this.debounceMs = options.debounceMs
    this.maxDebounceMs = options.maxDebounceMs ?? options.debounceMs * 4
    this.retryBaseMs = options.retryBaseMs ?? 500
    this.retryMaxMs = options.retryMaxMs ?? 60_000
    this.onMaterialized = options.onMaterialized
    this.onLockedTonRejected = options.onLockedTonRejected
    this.timers = options.timers ?? globalThis
    this.now = options.now ?? (() => Date.now())
    this.unknownItemReloadCooldownMs =
      options.unknownItemReloadCooldownMs ?? 500
  }

  /**
   * 文档加载完成时调用：加载 SQL 基线，并做一次**加载期对账**。
   *
   * <p>方向是 **SQL → 文档**（补齐文档缺的 ton/openedTon/remark），不是"把文档差异写回 SQL"。
   * 依据：打开单据/重连本身不该产生写库——否则每次进入协作房间都会白顶一次
   * `mk_quote_sheet.version`，而且断线期间的半截文档会被当成用户编辑写回。
   * 补齐后再把文档整体当作 `lastSeen`，之后的真实编辑才进入差异队列
   * （见测试「文档里整行消失」「净变化为零」钉住的两条语义）。</p>
   */
  async syncOnLoad(room: string, doc: Y.Doc): Promise<void> {
    let snapshot = readQuoteSheetSnapshot(doc)
    const state = this.ensureRoom(room, snapshot.meta.sheetId)
    await this.ensureBaseline(state, snapshot.meta.sheetId)
    if (
      this.backfillMissingBaselineFields(
        doc,
        state.baseline,
        snapshot,
        state.baseline.keys(),
      )
    ) {
      snapshot = readQuoteSheetSnapshot(doc)
    }
    this.applyDocumentDiff(state, snapshot, SYSTEM_ACTOR_ID, 'load')
    if (state.pending.size > 0) this.scheduleFlush(state, 0)
  }

  /** 文档每次变更时调用（`onChange`），还是按「这一行/这一格被谁改成什么」归因。 */
  async observe(room: string, doc: Y.Doc, actorId: string): Promise<void> {
    let snapshot = readQuoteSheetSnapshot(doc)
    const state = this.ensureRoom(room, snapshot.meta.sheetId)
    if (
      state.sheetId !== snapshot.meta.sheetId &&
      snapshot.meta.sheetId !== null
    ) {
      state.sheetId = snapshot.meta.sheetId
      state.baselineLoaded = false
      state.baseline = new Map()
      state.lastSeen = new Map()
      state.seenFields = new Map()
    }
    await this.ensureBaseline(state, snapshot.meta.sheetId)
    /*
     * 兜底自愈（无 Redis 单实例模式或 collab:structure 通知略晚于客户端编辑时）：
     * 如果文档里出现了当前基线未知的 itemId（典型场景：Java REST 刚 POST /items 新增一行），
     * 在冷却窗口允许的情况下先向 SQL 重拉一次基线，避免新行改动被永久误丢弃。
     */
    if (
      state.baselineLoaded &&
      this.hasUnknownItem(state, snapshot) &&
      this.now() - state.lastBaselineReloadAt >=
        this.unknownItemReloadCooldownMs
    ) {
      await this.reloadBaseline(room)
    }
    /*
     * 防止未播种行单字段编辑抹掉同行兄弟字段：
     * 若客户端对一条此前未在 Y.Doc 中出现过（!seenFields.has(itemId)）的行只写入了单个字段
     * （例如只改 openedTon），立即把 SQL 基线里非空的其它字段以 SERVER_SYNC_ORIGIN 补进 Y.Doc，
     * 避免对端/前端回读把 ton/remark 覆盖为 undefined。
     */
    const unseededItemIds: string[] = []
    for (const itemId of snapshot.items.keys()) {
      if (!state.seenFields.has(itemId) && state.baseline.has(itemId)) {
        unseededItemIds.push(itemId)
      }
    }
    if (
      unseededItemIds.length > 0 &&
      this.backfillMissingBaselineFields(
        doc,
        state.baseline,
        snapshot,
        unseededItemIds,
      )
    ) {
      snapshot = readQuoteSheetSnapshot(doc)
    }
    this.applyDocumentDiff(state, snapshot, actorId)
    if (state.pending.size > 0) this.scheduleFlush(state, this.debounceMs)
  }

  /**
   * 刷新指定房间的 SQL 物化基线（供 `collab:structure` 通知与未知行自愈共用）。
   *
   * <p>REST 新增的行会立刻进入基线，后续或已挂起的 ton/openedTon/remark 改动即可正常落库；
   * REST 删除的行会从基线与 pending 移除，避免再对其发无效 UPDATE；
   * REST 修改过的行值会用服务端 origin（{@link SERVER_SYNC_ORIGIN}）同步回 Y.Doc，
   * 防止下一次编辑另一字段时用 Y.Doc 里的旧值把 REST 改动覆写回去。</p>
   */
  async reloadBaseline(
    room: string,
    doc?: Y.Doc,
    actorId: string = SYSTEM_ACTOR_ID,
  ): Promise<void> {
    const state = this.ensureRoom(room, null)
    const sheetId = state.sheetId
    if (sheetId === null) return
    const prevBaseline = state.baseline
    const wasBaselineLoaded = state.baselineLoaded
    const nextBaseline = await this.store.loadQuoteMaterialized(room, sheetId)
    state.baseline = nextBaseline
    state.baselineLoaded = true
    state.lastBaselineReloadAt = this.now()

    // 清理已被 SQL 删除行的 pending；保留仍存在且尚待刷盘的 pending。
    const removedIds: string[] = []
    for (const itemId of [...state.pending.keys()]) {
      if (!nextBaseline.has(itemId)) {
        state.pending.delete(itemId)
      }
    }
    if (wasBaselineLoaded) {
      for (const itemId of prevBaseline.keys()) {
        if (!nextBaseline.has(itemId)) {
          removedIds.push(itemId)
          state.lastSeen.delete(itemId)
          state.seenFields.delete(itemId)
        }
      }
    }

    if (doc) {
      const beforeSnapshot = readQuoteSheetSnapshot(doc)
      const upsert = new Map<
        string,
        {
          ton?: number | null
          openedTon?: number | null
          remark?: string | null
        }
      >()

      for (const [itemId, nextRecord] of nextBaseline) {
        const prevRecord = prevBaseline.get(itemId)
        const pending = state.pending.get(itemId)

        if (!pending) {
          if (wasBaselineLoaded && !prevRecord) {
            // REST 新增行：若文档里还没有该行则把 SQL 初始值同步进 Y.Doc；
            // 若用户已在通知到达前抢先在 Y.Doc 写入单个字段，保留用户已写字段并补齐缺失的非空兄弟字段，
            // 防止回读抹掉 REST 已落库的其它字段。
            if (!beforeSnapshot.items.has(itemId)) {
              upsert.set(itemId, {
                ton: nextRecord.ton,
                openedTon: nextRecord.openedTon,
                remark: nextRecord.remark,
              })
            } else {
              const present = beforeSnapshot.presentFields?.get(itemId)
              const partialPatch: {
                ton?: number | null
                openedTon?: number | null
                remark?: string | null
              } = {}
              if (!present?.ton && nextRecord.ton !== null) {
                partialPatch.ton = nextRecord.ton
              }
              if (!present?.openedTon && nextRecord.openedTon !== null) {
                partialPatch.openedTon = nextRecord.openedTon
              }
              if (!present?.remark && nextRecord.remark !== null) {
                partialPatch.remark = nextRecord.remark
              }
              if (
                'ton' in partialPatch ||
                'openedTon' in partialPatch ||
                'remark' in partialPatch
              ) {
                upsert.set(itemId, partialPatch)
              }
            }
          } else {
            // 已有行且无待刷盘编辑：以 SQL 权威值回同步到 Y.Doc，避免旧值覆写 REST 改动。
            upsert.set(itemId, {
              ton: nextRecord.ton,
              openedTon: nextRecord.openedTon,
              remark: nextRecord.remark,
            })
          }
          continue
        }

        // 有待刷盘协作编辑：按字段合并，不覆盖用户未落盘改动，同时吸收 REST 改动的另一字段。
        const patch: {
          ton?: number | null
          openedTon?: number | null
          remark?: string | null
        } = {}
        const tonModifiedByPending =
          prevRecord !== undefined && pending.value.ton !== prevRecord.ton
        const openedTonModifiedByPending =
          prevRecord !== undefined &&
          pending.value.openedTon !== prevRecord.openedTon
        const remarkModifiedByPending =
          prevRecord !== undefined && pending.value.remark !== prevRecord.remark

        if (!tonModifiedByPending && nextRecord.ton !== pending.value.ton) {
          patch.ton = nextRecord.ton
          pending.value = { ...pending.value, ton: nextRecord.ton }
        }
        if (
          !openedTonModifiedByPending &&
          nextRecord.openedTon !== pending.value.openedTon
        ) {
          patch.openedTon = nextRecord.openedTon
          pending.value = { ...pending.value, openedTon: nextRecord.openedTon }
        }
        if (
          !remarkModifiedByPending &&
          nextRecord.remark !== pending.value.remark
        ) {
          patch.remark = nextRecord.remark
          pending.value = { ...pending.value, remark: nextRecord.remark }
        }
        if ('ton' in patch || 'openedTon' in patch || 'remark' in patch) {
          upsert.set(itemId, patch)
        }
        if (quoteItemRecordsEqual(pending.value, nextRecord)) {
          state.pending.delete(itemId)
        }
      }

      if (upsert.size > 0 || removedIds.length > 0) {
        applyQuoteSheetDocPatch(
          doc,
          { upsert, remove: removedIds },
          SERVER_SYNC_ORIGIN,
        )
      }

      const afterSnapshot = readQuoteSheetSnapshot(doc)
      for (const [itemId, nextRecord] of nextBaseline) {
        if (!state.lastSeen.has(itemId)) {
          state.lastSeen.set(itemId, nextRecord)
        } else if (upsert.has(itemId)) {
          const docValue = afterSnapshot.items.get(itemId)
          state.lastSeen.set(itemId, mergeWithBaseline(nextRecord, docValue))
          state.seenFields.set(itemId, {
            ton: docValue?.ton !== undefined,
            openedTon: docValue?.openedTon !== undefined,
            remark: docValue?.remark !== undefined,
          })
        }
      }

      this.applyDocumentDiff(state, afterSnapshot, actorId, 'load')
      if (state.pending.size > 0) this.scheduleFlush(state, this.debounceMs)
      return
    }

    // 新增行补进 lastSeen 的基线态（若此前尚未在文档里见过，避免误把 SQL 初始值当成新编辑）
    for (const [itemId, record] of nextBaseline) {
      if (!state.lastSeen.has(itemId)) {
        state.lastSeen.set(itemId, record)
      }
    }
  }

  /** 报价单被 REST 删除时释放房间内存与计时器。 */
  invalidateRoom(room: string): void {
    const state = this.rooms.get(room)
    if (!state) return
    if (state.timer) {
      this.timers.clearTimeout(state.timer)
      state.timer = null
    }
    this.rooms.delete(room)
  }

  /** 立即物化某房间（断连 flush / 关闭 flush）；无变更时返回 null。 */
  async flushRoom(room: string): Promise<QuoteMaterializeResult | null> {
    const state = this.rooms.get(room)
    if (!state || state.pending.size === 0) return null
    if (state.timer) {
      this.timers.clearTimeout(state.timer)
      state.timer = null
    }
    const previous = state.flushChain
    const run = previous.then(() => this.runFlush(state))
    state.flushChain = run.then(
      () => undefined,
      () => undefined,
    )
    return run
  }

  async flushAll(): Promise<void> {
    const rooms = [...this.rooms.values()]
      .filter((state) => state.pending.size > 0)
      .map((state) => state.room)
    await Promise.allSettled(rooms.map((room) => this.flushRoom(room)))
  }

  metrics(): QuoteMaterializerMetrics {
    let pendingRooms = 0
    let pendingItems = 0
    let retryingRooms = 0
    for (const state of this.rooms.values()) {
      if (state.pending.size > 0) pendingRooms += 1
      pendingItems += state.pending.size
      if (state.lastError !== null) retryingRooms += 1
    }
    return {
      rooms: this.rooms.size,
      pendingRooms,
      pendingItems,
      retryingRooms,
      ignoredItems: this.ignoredItems,
      lastError: this.lastError,
    }
  }

  sheetIdOf(room: string): string | null {
    return this.rooms.get(room)?.sheetId ?? null
  }

  dispose(): void {
    for (const state of this.rooms.values()) {
      if (state.timer) {
        this.timers.clearTimeout(state.timer)
        state.timer = null
      }
    }
  }

  private ensureRoom(
    room: string,
    sheetIdFromDoc: string | null,
  ): QuoteRoomState {
    const existing = this.rooms.get(room)
    if (existing) {
      if (existing.sheetId === null && sheetIdFromDoc !== null) {
        existing.sheetId = sheetIdFromDoc
      }
      return existing
    }
    const state: QuoteRoomState = {
      room,
      sheetId: sheetIdFromDoc ?? parseRoom(room).sheetId,
      baseline: new Map(),
      lastSeen: new Map(),
      seenFields: new Map(),
      pending: new Map(),
      timer: null,
      retryDelayMs: 0,
      flushChain: Promise.resolve(),
      baselineLoaded: false,
      lastBaselineReloadAt: 0,
      pendingSince: null,
      lastError: null,
      lastVersion: null,
    }
    this.rooms.set(room, state)
    return state
  }

  private async ensureBaseline(
    state: QuoteRoomState,
    sheetIdFromDoc: string | null,
  ): Promise<void> {
    if (state.baselineLoaded) return
    const sheetId = sheetIdFromDoc ?? state.sheetId
    if (sheetId === null) {
      this.logger.warn('无法确定报价单 id，暂不物化（等待文档 meta.sheetId）', {
        room: state.room,
      })
      return
    }
    state.sheetId = sheetId
    state.baseline = await this.store.loadQuoteMaterialized(state.room, sheetId)
    state.lastSeen = new Map(state.baseline)
    state.baselineLoaded = true
    state.lastBaselineReloadAt = this.now()
  }

  private hasUnknownItem(
    state: QuoteRoomState,
    snapshot: ReturnType<typeof readQuoteSheetSnapshot>,
  ): boolean {
    for (const itemId of snapshot.items.keys()) {
      if (!state.baseline.has(itemId)) return true
    }
    return false
  }

  /** 将 SQL 基线中非空且 Y.Doc 尚未携带的兄弟字段以 SERVER_SYNC_ORIGIN 补齐到 Y.Doc。 */
  private backfillMissingBaselineFields(
    doc: Y.Doc,
    baseline: Map<string, QuoteSheetItemRecord>,
    snapshot: ReturnType<typeof readQuoteSheetSnapshot>,
    itemIds: Iterable<string>,
  ): boolean {
    const upsert = new Map<
      string,
      { ton?: number | null; openedTon?: number | null; remark?: string | null }
    >()
    for (const itemId of itemIds) {
      const record = baseline.get(itemId)
      if (!record) continue
      const present = snapshot.presentFields?.get(itemId)
      const patch: {
        ton?: number | null
        openedTon?: number | null
        remark?: string | null
      } = {}
      if (!present?.ton && record.ton !== null) {
        patch.ton = record.ton
      }
      if (!present?.openedTon && record.openedTon !== null) {
        patch.openedTon = record.openedTon
      }
      if (!present?.remark && record.remark !== null) {
        patch.remark = record.remark
      }
      if ('ton' in patch || 'openedTon' in patch || 'remark' in patch) {
        upsert.set(itemId, patch)
      }
    }
    if (upsert.size === 0) return false
    return applyQuoteSheetDocPatch(doc, { upsert }, SERVER_SYNC_ORIGIN)
  }

  /** 对比 lastSeen 与新快照，把「与 SQL 不同的行」记进 pending。 */
  private applyDocumentDiff(
    state: QuoteRoomState,
    snapshot: ReturnType<typeof readQuoteSheetSnapshot>,
    actorId: string,
    mode: 'load' | 'change' = 'change',
  ): void {
    const nextSeen = new Map<string, QuoteSheetItemRecord>()
    const nextFields = new Map<
      string,
      { ton: boolean; openedTon: boolean; remark: boolean }
    >()
    for (const [itemId, value] of snapshot.items) {
      const baseline = state.baseline.get(itemId)
      const present = snapshot.presentFields?.get(itemId)
      const fields = {
        ton: value?.ton !== undefined || Boolean(present?.ton),
        openedTon:
          value?.openedTon !== undefined || Boolean(present?.openedTon),
        remark: value?.remark !== undefined || Boolean(present?.remark),
      }
      nextFields.set(itemId, fields)
      /*
       * 缺字段的语义按阶段/历史区分：
       * - `load`（打开单据/重连）：缺字段只表示"这条文档没写过该字段"（旧版本、断线半截），
       *   取 SQL 基线值，否则每次进房间都会把备注/吨位/已开吨位写成 NULL；
       * - `change`（运行期）：显式携带键（含显式写 null/空串）按文档值处理；
       *   上一次真实存在过、这次被删键 = 用户清空该字段 → NULL；
       *   从未出现过的字段仍沿用基线（否则"只改吨位"会顺手把备注或已开吨位清空）。
       */
      const previousFields = state.seenFields.get(itemId)
      const docRecord = toQuoteItemRecord(value)
      const record =
        mode === 'load'
          ? mergeWithBaseline(baseline, value)
          : {
              ton: fields.ton
                ? docRecord.ton
                : previousFields?.ton
                  ? null
                  : (baseline?.ton ?? null),
              openedTon: fields.openedTon
                ? docRecord.openedTon
                : previousFields?.openedTon
                  ? null
                  : (baseline?.openedTon ?? null),
              remark: fields.remark
                ? docRecord.remark
                : previousFields?.remark
                  ? null
                  : (baseline?.remark ?? null),
            }
      nextSeen.set(itemId, record)
      const previous = state.lastSeen.get(itemId)
      if (previous && quoteItemRecordsEqual(previous, record)) continue
      this.recordPending(state, itemId, record, actorId)
    }
    /*
     * 文档里整行消失：**不删明细行**（行结构归 REST，CRDT 没有删行操作），
     * 保留 SQL 原值、静默忽略。从 lastSeen 移除即可——该行以后若再出现会重新参与 diff。
     */
    for (const itemId of state.lastSeen.keys()) {
      if (nextSeen.has(itemId)) continue
      this.logger.debug('文档中的明细行被移除：忽略（不删 SQL 行）', {
        room: state.room,
        itemId,
      })
    }
    state.lastSeen = nextSeen
    state.seenFields = nextFields
  }

  private recordPending(
    state: QuoteRoomState,
    itemId: string,
    record: QuoteSheetItemRecord,
    actorId: string,
  ): void {
    const baseline = state.baseline.get(itemId)
    if (!baseline) {
      /*
       * 只更新语义：SQL 里没有这行（结构未落库、隔断行、或已被 REST 删除）。
       * 直接丢弃，不插行——否则协作端可以凭空"造"出没有规格的明细行。
       * 也绝不能把它当变更排进队列，否则会白顶一次 mk_quote_sheet.version。
       */
      this.ignoredItems += 1
      state.pending.delete(itemId)
      return
    }
    if (quoteItemRecordsEqual(baseline, record)) {
      // 净变化为零（改回原值/清空一个本来就空的字段）：不写库、不加版本。
      state.pending.delete(itemId)
      return
    }
    state.pending.set(itemId, { value: record, actorId })
    if (state.pendingSince === null) state.pendingSince = this.now()
  }

  private scheduleFlush(state: QuoteRoomState, delayMs: number): void {
    if (state.pending.size === 0) return
    if (state.timer) {
      this.timers.clearTimeout(state.timer)
      state.timer = null
    }
    const elapsed =
      state.pendingSince === null ? 0 : this.now() - state.pendingSince
    const remaining = Math.max(0, this.maxDebounceMs - elapsed)
    const effectiveDelay = Math.min(delayMs, remaining)
    const timer = this.timers.setTimeout(() => {
      state.timer = null
      void this.flushRoom(state.room).catch((error: unknown) => {
        this.logger.error('报价单物化失败，进入退避重试', {
          room: state.room,
          error: error instanceof Error ? error.message : String(error),
        })
      })
    }, effectiveDelay)
    timer.unref?.()
    state.timer = timer
  }

  private async runFlush(
    state: QuoteRoomState,
  ): Promise<QuoteMaterializeResult | null> {
    const sheetId = state.sheetId
    if (sheetId === null) {
      this.logger.warn('缺少 sheetId，报价单物化暂缓', { room: state.room })
      this.scheduleRetry(state)
      return null
    }
    if (state.pending.size === 0) return null

    const batch = new Map(state.pending)
    const lagMs =
      state.pendingSince === null
        ? 0
        : Math.max(0, this.now() - state.pendingSince)
    const changes = [...batch.entries()].map(([itemId, change]) => ({
      itemId,
      ton: change.value.ton,
      openedTon: change.value.openedTon,
      remark: change.value.remark,
      actorId: change.actorId,
    }))
    const dominantActor =
      changes.length > 0 ? changes[changes.length - 1].actorId : SYSTEM_ACTOR_ID

    try {
      const result = await this.store.applyQuoteChanges({
        room: state.room,
        sheetId,
        changes,
        actorId: dominantActor,
      })
      const revertedTons = new Map<string, number | null>()
      for (const [itemId, change] of batch) {
        const applied = result.appliedRecords?.get(itemId)
        if (applied) {
          state.baseline.set(itemId, applied)
        } else if (result.updated > 0) {
          state.baseline.set(itemId, change.value)
        }
        // await 期间同一行又被改了：保留新的 pending，下一轮再物化。
        if (state.pending.get(itemId) === change) state.pending.delete(itemId)
        if (
          applied &&
          result.skippedLockedTonItemIds?.includes(itemId) &&
          !state.pending.has(itemId)
        ) {
          revertedTons.set(itemId, applied.ton)
        }
      }
      state.retryDelayMs = 0
      state.pendingSince = null
      state.lastError = null
      if (result.updated > 0) {
        state.lastVersion = result.version
      }
      this.logger.info('报价单物化完成', {
        room: state.room,
        sheetId,
        version: result.version,
        updated: result.updated,
        ...(revertedTons.size > 0
          ? { skippedLockedTonItems: revertedTons.size }
          : {}),
      })
      if (revertedTons.size > 0 && this.onLockedTonRejected) {
        for (const [itemId, ton] of revertedTons) {
          const seen = state.lastSeen.get(itemId)
          if (seen) state.lastSeen.set(itemId, { ...seen, ton })
          const fields = state.seenFields.get(itemId)
          if (fields) {
            state.seenFields.set(itemId, { ...fields, ton: ton !== null })
          }
        }
        try {
          await this.onLockedTonRejected({
            room: state.room,
            sheetId,
            revertedTons,
          })
        } catch (error) {
          this.logger.warn('报价单锁定 ton 回写文档失败（不影响落库）', {
            room: state.room,
            error: error instanceof Error ? error.message : String(error),
          })
        }
      }
      if (result.updated > 0 && this.onMaterialized) {
        try {
          await this.onMaterialized({
            room: state.room,
            sheetId,
            version: result.version,
            updated: result.updated,
            lagMs,
          })
        } catch (error) {
          this.logger.warn('报价单物化后回调失败（不影响落库）', {
            room: state.room,
            error: error instanceof Error ? error.message : String(error),
          })
        }
      }
      if (state.pending.size > 0) {
        this.scheduleFlush(state, this.debounceMs)
      }
      return result
    } catch (error) {
      state.lastError = error instanceof Error ? error.message : String(error)
      this.lastError = state.lastError
      this.logger.error('报价单物化失败，保留 dirty 并重试', {
        room: state.room,
        sheetId,
        pending: state.pending.size,
        error: state.lastError,
      })
      this.scheduleRetry(state)
      throw error
    }
  }

  private scheduleRetry(state: QuoteRoomState): void {
    if (state.timer) {
      this.timers.clearTimeout(state.timer)
      state.timer = null
    }
    state.retryDelayMs = nextRetryDelayMs(
      state.retryDelayMs,
      this.retryBaseMs,
      this.retryMaxMs,
    )
    const timer = this.timers.setTimeout(() => {
      state.timer = null
      void this.flushRoom(state.room).catch(() => {
        // 下一次失败会继续 scheduleRetry；这里避免未处理的 rejection。
      })
    }, state.retryDelayMs)
    timer.unref?.()
    state.timer = timer
  }
}
